package com.kaya.scamshield.audio

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.InputStream

/**
 * Deterministic Demo & Benchmark Harness audio source.
 * Streams 16 kHz mono PCM frames directly into the same AudioFrame pipeline as live mic,
 * firing exact monotonic timestamps when ground-truth scam trigger markers are reached.
 */
class DeterministicWavAudioSource(
    private val streamProvider: () -> InputStream,
    private val triggers: List<AudioTriggerMarker> = emptyList(),
    private val realTimePacing: Boolean = true,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val nanoClock: () -> Long = { System.nanoTime() },
    private val onTriggerReached: (AudioTriggerMarker, Long) -> Unit = { _, _ -> },
    private val onCompleted: () -> Unit = {}
) : AudioFrameSource {

    override val mode: AudioMode = AudioMode.DETERMINISTIC_WAV

    private val _health = MutableStateFlow(
        AudioSourceHealth(
            mode = mode,
            aecEnabled = false,
            nsEnabled = false,
            sampleRateHz = AudioConstants.SAMPLE_RATE_HZ,
            active = false,
            detail = "Ready"
        )
    )
    override val health: StateFlow<AudioSourceHealth> = _health.asStateFlow()

    private val _frames = MutableSharedFlow<AudioFrame>(
        replay = 0,
        extraBufferCapacity = 128,
        onBufferOverflow = BufferOverflow.SUSPEND
    )
    override val frames: Flow<AudioFrame> = _frames.asSharedFlow()

    private var playJob: Job? = null

    override fun start(scope: CoroutineScope) {
        if (playJob?.isActive == true) return

        playJob = scope.launch(dispatcher) {
            val parsed = try {
                streamProvider().use { WavParser.parse(it) }
            } catch (e: Exception) {
                _health.value = _health.value.copy(
                    active = false,
                    detail = "WAV parse error: ${e.message}"
                )
                return@launch
            }

            _health.value = _health.value.copy(
                active = true,
                detail = "Streaming deterministic PCM (${parsed.pcmSamples.size} samples)"
            )

            val pendingTriggers = triggers.sortedBy { it.spokenAtMs }.toMutableList()
            val frameSamples = AudioConstants.FRAME_SAMPLES
            val totalSamples = parsed.pcmSamples.size
            var offset = 0
            var frameIndex = 0L
            val playbackStartNanos = nanoClock()

            while (isActive && offset < totalSamples) {
                val end = minOf(offset + frameSamples, totalSamples)
                val frame = ShortArray(frameSamples)
                parsed.pcmSamples.copyInto(frame, destinationOffset = 0, startIndex = offset, endIndex = end)

                val relativeMs = (offset.toLong() * 1_000L) / AudioConstants.SAMPLE_RATE_HZ
                if (realTimePacing) {
                    val targetNanos = playbackStartNanos + (relativeMs * 1_000_000L)
                    val waitMs = (targetNanos - nanoClock()) / 1_000_000L
                    if (waitMs > 1L) {
                        delay(waitMs)
                    }
                }

                val nowNanos = nanoClock()
                val iterator = pendingTriggers.iterator()
                while (iterator.hasNext()) {
                    val marker = iterator.next()
                    if (relativeMs >= marker.spokenAtMs) {
                        onTriggerReached(marker, nowNanos)
                        iterator.remove()
                    }
                }

                _frames.emit(
                    AudioFrame(
                        samples = frame,
                        relativeMs = relativeMs,
                        capturedAtNanos = nowNanos,
                        frameIndex = frameIndex++
                    )
                )

                offset += frameSamples
            }

            _health.value = _health.value.copy(active = false, detail = "Completed")
            onCompleted()
        }
    }

    override suspend fun stop() {
        playJob?.cancel()
        playJob?.join()
        playJob = null
        _health.value = _health.value.copy(active = false, detail = "Stopped")
    }
}
