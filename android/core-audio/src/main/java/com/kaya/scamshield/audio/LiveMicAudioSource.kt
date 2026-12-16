package com.kaya.scamshield.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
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
import kotlin.math.abs

enum class LiveMicSourcePreference(val displayName: String, val audioSourceId: Int?) {
    AUTO("Auto (Best Call Source)", null),
    VOICE_COMMUNICATION("VOICE_COMMUNICATION", MediaRecorder.AudioSource.VOICE_COMMUNICATION),
    CAMCORDER("CAMCORDER", MediaRecorder.AudioSource.CAMCORDER),
    MIC("MIC", MediaRecorder.AudioSource.MIC),
    VOICE_RECOGNITION("VOICE_RECOGNITION", MediaRecorder.AudioSource.VOICE_RECOGNITION),
    UNPROCESSED("UNPROCESSED", if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.MIC)
}

/**
 * Live Call Mode ingestion via AudioRecord (16 kHz mono PCM).
 *
 * Key real-call fixes:
 *  - Disables hardware AcousticEchoCanceler (AEC) by default because during speakerphone calls,
 *    Android AEC uses the call downlink as its echo reference and cancels out the caller's voice.
 *  - Probes OEM-safe AudioSource fallback chain (`VOICE_COMMUNICATION -> CAMCORDER -> MIC ->
 *    VOICE_RECOGNITION -> UNPROCESSED`) and supports live source switching.
 *  - Runs a Dead-Mic / Zero-Energy Watchdog: if incoming peak amplitude stays near-zero
 *    for > 2.0 seconds, surfaces a clear diagnostic without failing silently.
 */
class LiveMicAudioSource(
    private val audioRouter: AudioRouter? = null,
    private val enableSpeakerphone: Boolean = true,
    private val enableAec: Boolean = false,
    private val enableNs: Boolean = false,
    private val sourcePreference: LiveMicSourcePreference = LiveMicSourcePreference.AUTO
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

            val (record, chosenName) = createBestAudioRecord(minBufBytes * 2)
            if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
                _health.value = AudioSourceHealth(
                    mode = mode,
                    aecEnabled = false,
                    nsEnabled = false,
                    sampleRateHz = AudioConstants.SAMPLE_RATE_HZ,
                    active = false,
                    detail = "AudioRecord init failed (check Mic permission or OEM mic lock)",
                    audioSourceName = chosenName
                )
                audioRouter?.restoreRouting()
                return@launch
            }

            audioRecord = record
            val sessionId = record.audioSessionId
            // Do NOT enable AEC by default during speakerphone capture (it cancels caller downlink voice)
            val aecActive = if (enableAec) attachAec(sessionId) else false
            val nsActive = if (enableNs) attachNs(sessionId) else false

            try {
                record.startRecording()
                val startNanos = SystemClock.elapsedRealtimeNanos()
                var frameIndex = 0L
                var lowEnergyFrames = 0
                var windowMaxPeak = 0f

                _health.value = AudioSourceHealth(
                    mode = mode,
                    aecEnabled = aecActive,
                    nsEnabled = nsActive,
                    sampleRateHz = AudioConstants.SAMPLE_RATE_HZ,
                    active = true,
                    detail = "Capturing 16kHz PCM ($chosenName • AEC=${if (aecActive) "ON" else "OFF"})",
                    audioSourceName = chosenName
                )

                val readBuffer = ShortArray(AudioConstants.FRAME_SAMPLES)
                while (isActive && record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    val readCount = record.read(readBuffer, 0, readBuffer.size, AudioRecord.READ_BLOCKING)
                    if (readCount == AudioConstants.FRAME_SAMPLES) {
                        var framePeak = 0
                        for (i in readBuffer.indices) {
                            val a = abs(readBuffer[i].toInt())
                            if (a > framePeak) framePeak = a
                        }
                        val peakNorm = (framePeak / 32768f).coerceIn(0f, 1f)
                        if (peakNorm > windowMaxPeak) windowMaxPeak = peakNorm

                        if (framePeak < DEAD_MIC_PEAK_THRESHOLD_PCM) {
                            lowEnergyFrames++
                        } else {
                            lowEnergyFrames = 0
                            if (_health.value.deadMicDetected) {
                                _health.value = _health.value.copy(
                                    deadMicDetected = false,
                                    peakAmplitude = peakNorm,
                                    detail = "Capturing 16kHz PCM ($chosenName • AEC=${if (aecActive) "ON" else "OFF"})"
                                )
                            }
                        }

                        // Dead-Mic Watchdog: > 2.0s (65 frames @ 32 ms) of near-zero PCM
                        if (lowEnergyFrames >= DEAD_MIC_FRAMES_THRESHOLD && lowEnergyFrames % 16 == 0) {
                            val inCall = audioRouter?.isInCallMode() == true
                            val spkOn = audioRouter?.isSpeakerphoneActive() == true
                            val diag = when {
                                inCall && !spkOn ->
                                    "Turn Speakerphone ON so mic can hear the caller ($chosenName)"
                                else ->
                                    "Call audio blocked by phone/OS ($chosenName zero PCM) — ensure Speakerphone is ON or switch mic source / Demo mode"
                            }
                            _health.value = _health.value.copy(
                                deadMicDetected = true,
                                peakAmplitude = peakNorm,
                                detail = diag
                            )
                        } else if (frameIndex % 10L == 0L) {
                            _health.value = _health.value.copy(peakAmplitude = windowMaxPeak)
                            windowMaxPeak = 0f
                        }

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
    private fun createBestAudioRecord(bufferSizeBytes: Int): Pair<AudioRecord?, String> {
        val ordered = mutableListOf<Pair<Int, String>>()
        sourcePreference.audioSourceId?.let { prefId ->
            ordered += prefId to sourcePreference.displayName
        }
        ordered += listOf(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION to "VOICE_COMM",
            MediaRecorder.AudioSource.CAMCORDER to "CAMCORDER",
            MediaRecorder.AudioSource.MIC to "MIC",
            MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOG"
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            ordered += MediaRecorder.AudioSource.UNPROCESSED to "UNPROCESSED"
        }

        for ((source, label) in ordered.distinctBy { it.first }) {
            try {
                val candidate = AudioRecord(
                    source,
                    AudioConstants.SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSizeBytes
                )
                if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                    return candidate to label
                }
                candidate.release()
            } catch (_: SecurityException) {
                return null to label
            } catch (_: IllegalArgumentException) {
                // Try next OEM fallback audio source
            }
        }
        return null to "NONE"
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
        _health.value = _health.value.copy(active = false, deadMicDetected = false, detail = "Stopped")
    }

    companion object {
        private const val DEAD_MIC_PEAK_THRESHOLD_PCM = 120 // < 0.0036 peak amplitude (digital mute / OEM block)
        private const val DEAD_MIC_FRAMES_THRESHOLD = 65   // 65 * 32ms = 2.08 seconds
    }
}
