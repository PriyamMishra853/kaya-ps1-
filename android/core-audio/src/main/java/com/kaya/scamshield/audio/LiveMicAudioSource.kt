package com.kaya.scamshield.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Live Call Mode ingestion via AudioRecord (16 kHz mono PCM) with hardware AEC & NoiseSuppressor.
 * Attempts VOICE_RECOGNITION first and falls back to MIC if unsupported by the OEM HAL.
 */
class LiveMicAudioSource(
    private val audioRouter: AudioRouter? = null,
    private val enableSpeakerphone: Boolean = true
) : AudioFrameSource {

    override val mode: AudioMode = AudioMode.LIVE_SPEAKERPHONE

    private val _health = MutableStateFlow(
        AudioSourceHealth(
            mode = mode,
            aecEnabled = false,
            nsEnabled = false,
            sampleRateHz = AudioConstants.SAMPLE_RATE_HZ,
            active = false,
            detail = "Idle"
        )
    )
    override val health: StateFlow<AudioSourceHealth> = _health.asStateFlow()

    private val _frames = MutableSharedFlow<AudioFrame>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val frames: Flow<AudioFrame> = _frames.asSharedFlow()

    private var captureJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null

    @SuppressLint("MissingPermission")
    override fun start(scope: CoroutineScope) {
        if (captureJob?.isActive == true) return

        captureJob = scope.launch(Dispatchers.IO) {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)

            if (enableSpeakerphone) {
                audioRouter?.enableSpeakerphone()
            }

            val minBufBytes = AudioRecord.getMinBufferSize(
                AudioConstants.SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(AudioConstants.FRAME_SAMPLES * 2 * 4)

            val record = createBestAudioRecord(minBufBytes * 2)
            if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
                _health.value = AudioSourceHealth(
                    mode = mode,
                    aecEnabled = false,
                    nsEnabled = false,
                    sampleRateHz = AudioConstants.SAMPLE_RATE_HZ,
                    active = false,
                    detail = "AudioRecord init failed (check RECORD_AUDIO permission or OEM mic lock)"
                )
                audioRouter?.restoreRouting()
                return@launch
            }

            audioRecord = record
            val sessionId = record.audioSessionId
            val aecActive = attachAec(sessionId)
            val nsActive = attachNs(sessionId)

            try {
                record.startRecording()
                val startNanos = SystemClock.elapsedRealtimeNanos()
                var frameIndex = 0L

                _health.value = AudioSourceHealth(
                    mode = mode,
                    aecEnabled = aecActive,
                    nsEnabled = nsActive,
                    sampleRateHz = AudioConstants.SAMPLE_RATE_HZ,
                    active = true,
                    detail = "Capturing live 16kHz PCM"
                )

                val readBuffer = ShortArray(AudioConstants.FRAME_SAMPLES)
                while (isActive && record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    val readCount = record.read(readBuffer, 0, readBuffer.size, AudioRecord.READ_BLOCKING)
                    if (readCount == AudioConstants.FRAME_SAMPLES) {
                        val nowNanos = SystemClock.elapsedRealtimeNanos()
                        val relMs = (nowNanos - startNanos) / 1_000_000L
                        _frames.tryEmit(
                            AudioFrame(
                                samples = readBuffer.copyOf(),
                                relativeMs = relMs,
                                capturedAtNanos = nowNanos,
                                frameIndex = frameIndex++
                            )
                        )
                    } else if (readCount < 0) {
                        _health.value = _health.value.copy(
                            active = false,
                            detail = "AudioRecord read error: $readCount"
                        )
                        break
                    }
                }
            } catch (sec: SecurityException) {
                _health.value = _health.value.copy(
                    active = false,
                    detail = "Missing RECORD_AUDIO permission: ${sec.message}"
                )
            } finally {
                cleanupAudioEffectsAndRecord()
            }
        }
    }

    override suspend fun stop() {
        captureJob?.cancel()
        captureJob?.join()
        captureJob = null
        cleanupAudioEffectsAndRecord()
    }

    @SuppressLint("MissingPermission")
    private fun createBestAudioRecord(bufferSizeBytes: Int): AudioRecord? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (source in sources) {
            try {
                val candidate = AudioRecord(
                    source,
                    AudioConstants.SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSizeBytes
                )
                if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                    return candidate
                }
                candidate.release()
            } catch (_: SecurityException) {
                return null
            } catch (_: IllegalArgumentException) {
                // Try fallback source
            }
        }
        return null
    }

    private fun attachAec(sessionId: Int): Boolean {
        return try {
            if (AcousticEchoCanceler.isAvailable()) {
                aec = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
                aec?.enabled == true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun attachNs(sessionId: Int): Boolean {
        return try {
            if (NoiseSuppressor.isAvailable()) {
                ns = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
                ns?.enabled == true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun cleanupAudioEffectsAndRecord() {
        try {
            aec?.release()
        } catch (_: Exception) {
        } finally {
            aec = null
        }

        try {
            ns?.release()
        } catch (_: Exception) {
        } finally {
            ns = null
        }

        try {
            audioRecord?.let {
                if (it.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    it.stop()
                }
                it.release()
            }
        } catch (_: Exception) {
        } finally {
            audioRecord = null
        }

        audioRouter?.restoreRouting()
        _health.value = _health.value.copy(active = false, detail = "Stopped")
    }
}
