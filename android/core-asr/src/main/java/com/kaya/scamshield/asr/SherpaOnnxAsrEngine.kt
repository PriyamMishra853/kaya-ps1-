package com.kaya.scamshield.asr

import android.content.res.AssetManager
import android.os.SystemClock
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.kaya.scamshield.audio.AudioConstants
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * 100% offline Hinglish ASR powered by sherpa-onnx (static-link ONNX Runtime) + Whisper Tiny INT8.
 * Decodes VAD-gated micro-chunks on a bounded 2-thread executor, normalizes Devanagari/Romanized
 * Hinglish into canonical tokens, and deduplicates overlapping rolling windows.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SherpaOnnxAsrEngine(
    private val assetManager: AssetManager?,
    private val config: AsrConfig = AsrConfig(),
    private val deduper: TranscriptOverlapDeduper = TranscriptOverlapDeduper(),
    private val inferenceDispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(2),
    private val nanoClock: () -> Long = { SystemClock.elapsedRealtimeNanos() }
) : StreamingAsrEngine {

    private val _health = MutableStateFlow(
        AsrHealth(
            initialized = false,
            modelName = "whisper-tiny-int8 (${config.language.ifEmpty { "auto" }})",
            lastChunkLatencyMs = 0L,
            avgChunkLatencyMs = 0L,
            chunksProcessed = 0L,
            detail = "Not initialized"
        )
    )
    override val health: StateFlow<AsrHealth> = _health.asStateFlow()

    private val _transcripts = MutableSharedFlow<TranscriptSegment>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val transcripts: Flow<TranscriptSegment> = _transcripts.asSharedFlow()

    private var recognizer: OfflineRecognizer? = null
    private val recognizerLock = Any()
    @Volatile
    private var released = false
    private val utteranceSeq = AtomicLong(1L)
    private var totalLatencyMs = 0L
    private var processedCount = 0L

    override suspend fun initialize() = withContext(inferenceDispatcher) {
        synchronized(recognizerLock) {
            if (released || recognizer != null) return@withContext
            try {
                val whisperConfig = OfflineWhisperModelConfig(
                    encoder = config.encoderAssetPath,
                    decoder = config.decoderAssetPath,
                    language = config.language,
                    task = config.task,
                    tailPaddings = -1
                )
                val modelConfig = OfflineModelConfig(
                    whisper = whisperConfig,
                    tokens = config.tokensAssetPath,
                    numThreads = config.numThreads,
                    provider = "cpu",
                    debug = false
                )
                val recognizerConfig = OfflineRecognizerConfig(
                    featConfig = FeatureConfig(
                        sampleRate = AudioConstants.SAMPLE_RATE_HZ,
                        featureDim = 80,
                        dither = 0.0f
                    ),
                    modelConfig = modelConfig,
                    decodingMethod = "greedy_search"
                )

                recognizer = OfflineRecognizer(
                    assetManager = if (config.useAssetManager) assetManager else null,
                    config = recognizerConfig
                )

                _health.value = _health.value.copy(
                    initialized = true,
                    detail = "Ready (offline Whisper INT8)"
                )
            } catch (t: Throwable) {
                _health.value = _health.value.copy(
                    initialized = false,
                    detail = "ASR init failed: ${t.message ?: t.javaClass.simpleName}"
                )
                throw t
            }
        }
    }

    override suspend fun processAudioChunk(
        pcm16k: ShortArray,
        startMs: Long,
        endMs: Long,
        isEndpointFlush: Boolean
    ) {
        if (pcm16k.isEmpty() || released) return

        val decodeResult = withContext(inferenceDispatcher) {
            val tStart = nanoClock()
            var peak = 0f
            var sumSq = 0.0
            val floatSamples = FloatArray(pcm16k.size) { idx ->
                val v = pcm16k[idx] / 32768.0f
                val a = kotlin.math.abs(v)
                if (a > peak) peak = a
                sumSq += v * v
                v
            }
            val rms = kotlin.math.sqrt(sumSq / pcm16k.size.coerceAtLeast(1)).toFloat()
            // Skip near-silent / dead-mic chunks so Whisper never hallucinates on static noise
            if (peak < 0.012f || rms < 0.002f) {
                return@withContext null
            }
            // Bounded Soft-AGC boost for quiet speakerphone speech before Whisper Tiny
            if (peak in 0.012f..0.45f) {
                val gain = (0.62f / peak).coerceAtMost(5.5f)
                for (i in floatSamples.indices) {
                    floatSamples[i] = (floatSamples[i] * gain).coerceIn(-1f, 1f)
                }
            }

            // Serialize all native JNI calls with release() to prevent use-after-free crashes
            val text = synchronized(recognizerLock) {
                val activeRecognizer = recognizer
                if (released || activeRecognizer == null) {
                    return@withContext null
                }
                val stream = activeRecognizer.createStream()
                try {
                    stream.acceptWaveform(floatSamples, AudioConstants.SAMPLE_RATE_HZ)
                    activeRecognizer.decode(stream)
                    activeRecognizer.getResult(stream).text
                } finally {
                    stream.release()
                }
            }
            val tEnd = nanoClock()
            val latencyMs = ((tEnd - tStart) / 1_000_000L).coerceAtLeast(0L)
            Triple(text, latencyMs, tEnd)
        } ?: return

        val rawDecoded = decodeResult.first
        val latencyMs = decodeResult.second
        val emittedNanos = decodeResult.third

        processedCount++
        totalLatencyMs += latencyMs
        val avgMs = totalLatencyMs / processedCount

        val cleanedRaw = HinglishNormalizer.stripAsrArtifacts(rawDecoded)
        val canonicalFull = HinglishNormalizer.normalize(cleanedRaw)
        val (_, deltaCanonical) = deduper.appendAndExtractDelta(cleanedRaw, canonicalFull)

        _health.value = _health.value.copy(
            lastChunkLatencyMs = latencyMs,
            avgChunkLatencyMs = avgMs,
            chunksProcessed = processedCount,
            detail = if (latencyMs > config.softChunkTimeoutMs) {
                "Slow decode (${latencyMs}ms > ${config.softChunkTimeoutMs}ms)"
            } else {
                "Active (${latencyMs}ms)"
            }
        )

        val currentUttId = "utt-${utteranceSeq.get()}"
        if (cleanedRaw.isNotEmpty() || canonicalFull.isNotEmpty()) {
            _transcripts.emit(
                TranscriptSegment(
                    id = currentUttId,
                    rawText = cleanedRaw.ifEmpty { canonicalFull },
                    canonicalRomanText = deltaCanonical,
                    startMs = startMs,
                    endMs = endMs,
                    emittedAtNanos = emittedNanos,
                    inferenceLatencyMs = latencyMs,
                    isPartial = !isEndpointFlush
                )
            )
        }
        if (isEndpointFlush) {
            utteranceSeq.incrementAndGet()
        }
    }

    override fun resetSession() {
        deduper.reset()
        utteranceSeq.set(1L)
        totalLatencyMs = 0L
        processedCount = 0L
        _health.value = _health.value.copy(
            lastChunkLatencyMs = 0L,
            avgChunkLatencyMs = 0L,
            chunksProcessed = 0L,
            detail = if (recognizer != null) "Session reset" else "Not initialized"
        )
    }

    override fun release() {
        released = true
        resetSession()
        synchronized(recognizerLock) {
            try {
                recognizer?.release()
            } catch (_: Exception) {
            } finally {
                recognizer = null
                _health.value = _health.value.copy(initialized = false, detail = "Released")
            }
        }
    }
}
