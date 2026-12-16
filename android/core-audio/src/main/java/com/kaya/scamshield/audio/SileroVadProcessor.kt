package com.kaya.scamshield.audio

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Silero VAD v5 ONNX processor running 100% locally via onnxruntime-android.
 * Expects 512-sample 16 kHz frames (32 ms) and prepends the 64-sample context tail.
 */
class SileroVadProcessor(
    modelBytes: ByteArray
) : VadProcessor {

    override val name: String = "SileroVadV5"

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val srIsScalar: Boolean

    private val context = FloatArray(AudioConstants.SILERO_CONTEXT_SAMPLES)
    private val inputBuffer = FloatArray(AudioConstants.SILERO_CONTEXT_SAMPLES + AudioConstants.FRAME_SAMPLES)
    private var state = FloatArray(2 * 1 * 128)
    @Volatile
    private var released = false

    init {
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(1)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        session = env.createSession(modelBytes, opts)
        val srInfo = session.inputInfo["sr"]?.info as? TensorInfo
        srIsScalar = srInfo?.shape?.isEmpty() == true
    }

    @Synchronized
    override fun detectSpeechProbability(frame512: ShortArray): Float {
        if (released) return 0f
        require(frame512.size == AudioConstants.FRAME_SAMPLES) {
            "SileroVadProcessor requires ${AudioConstants.FRAME_SAMPLES} samples, got ${frame512.size}"
        }

        // Prepend previous 64-sample context tail
        context.copyInto(inputBuffer, destinationOffset = 0)
        for (i in frame512.indices) {
            inputBuffer[AudioConstants.SILERO_CONTEXT_SAMPLES + i] = frame512[i] / 32768.0f
        }
        // Save last 64 samples of current frame for next call
        inputBuffer.copyInto(
            destination = context,
            destinationOffset = 0,
            startIndex = AudioConstants.FRAME_SAMPLES,
            endIndex = AudioConstants.FRAME_SAMPLES + AudioConstants.SILERO_CONTEXT_SAMPLES
        )

        var inputTensor: OnnxTensor? = null
        var stateTensor: OnnxTensor? = null
        var srTensor: OnnxTensor? = null
        var result: OrtSession.Result? = null

        return try {
            inputTensor = OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(inputBuffer),
                longArrayOf(1L, inputBuffer.size.toLong())
            )
            stateTensor = OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(state),
                longArrayOf(2L, 1L, 128L)
            )
            srTensor = if (srIsScalar) {
                OnnxTensor.createTensor(env, AudioConstants.SAMPLE_RATE_HZ.toLong())
            } else {
                OnnxTensor.createTensor(
                    env,
                    LongBuffer.wrap(longArrayOf(AudioConstants.SAMPLE_RATE_HZ.toLong())),
                    longArrayOf(1L)
                )
            }

            result = session.run(
                mapOf(
                    "input" to inputTensor,
                    "state" to stateTensor,
                    "sr" to srTensor
                )
            )

            @Suppress("UNCHECKED_CAST")
            val outputArr = result.get(0).value as Array<FloatArray>
            val prob = outputArr[0][0].coerceIn(0f, 1f)

            @Suppress("UNCHECKED_CAST")
            val nextState = result.get(1).value as Array<Array<FloatArray>>
            var idx = 0
            for (d0 in 0 until 2) {
                for (d2 in 0 until 128) {
                    state[idx++] = nextState[d0][0][d2]
                }
            }
            prob
        } finally {
            result?.close()
            inputTensor?.close()
            stateTensor?.close()
            srTensor?.close()
        }
    }

    @Synchronized
    override fun reset() {
        context.fill(0f)
        inputBuffer.fill(0f)
        state.fill(0f)
    }

    @Synchronized
    override fun release() {
        if (released) return
        released = true
        reset()
        try {
            session.close()
        } catch (_: Exception) {
        }
    }
}
