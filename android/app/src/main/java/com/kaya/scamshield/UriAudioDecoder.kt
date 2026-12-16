package com.kaya.scamshield

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import com.kaya.scamshield.audio.AudioConstants
import com.kaya.scamshield.audio.PcmResampler
import com.kaya.scamshield.audio.WavParser
import java.io.ByteArrayInputStream
import java.nio.ByteOrder

/**
 * Decodes any user-picked local audio recording (.wav, .mp3, .m4a, .aac, .ogg, .3gp)
 * strictly in volatile RAM using Android's built-in MediaExtractor + MediaCodec.
 * Zero disk copies, zero cloud calls, zero retained data.
 */
object UriAudioDecoder {

    private const val MAX_DURATION_SECONDS = 180
    private const val MAX_OUT_16K_SAMPLES = AudioConstants.SAMPLE_RATE_HZ * MAX_DURATION_SECONDS

    data class DecodedAudio(
        val displayName: String,
        val wav16kMonoBytes: ByteArray,
        val durationMs: Long
    )

    fun decodeToWav16kMono(context: Context, uri: Uri): DecodedAudio {
        val displayName = resolveDisplayName(context, uri)

        // Fast-path: check if file is already an uncompressed 16kHz 16-bit mono WAV
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        if (rawBytes != null && rawBytes.size >= 44 && rawBytes.size <= 25 * 1024 * 1024) {
            try {
                val parsed = WavParser.parse(ByteArrayInputStream(rawBytes))
                val durationMs = (parsed.pcmSamples.size * 1_000L) / AudioConstants.SAMPLE_RATE_HZ
                return DecodedAudio(
                    displayName = displayName,
                    wav16kMonoBytes = rawBytes,
                    durationMs = durationMs
                )
            } catch (_: Exception) {
                // Fall through to MediaExtractor/MediaCodec for compressed formats or non-16k WAVs
            }
        }

        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalStateException("Unable to open selected audio file.")

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            pfd.use { descriptor ->
                extractor.setDataSource(descriptor.fileDescriptor)
                var audioTrackIndex = -1
                var trackFormat: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        trackFormat = fmt
                        break
                    }
                }
                if (audioTrackIndex < 0 || trackFormat == null) {
                    throw IllegalArgumentException("Selected file does not contain an audio track.")
                }

                extractor.selectTrack(audioTrackIndex)
                val mime = trackFormat.getString(MediaFormat.KEY_MIME)!!
                var srcSampleRate = if (trackFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                } else {
                    AudioConstants.SAMPLE_RATE_HZ
                }
                var srcChannels = if (trackFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else {
                    1
                }
                var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

                codec = MediaCodec.createDecoderByType(mime).apply {
                    configure(trackFormat, null, null, 0)
                    start()
                }
                val activeCodec = codec!!

                val bufferInfo = MediaCodec.BufferInfo()
                val collectedMono16k = ArrayList<Short>(AudioConstants.SAMPLE_RATE_HZ * 10)
                var inputDone = false
                var outputDone = false
                var idleRounds = 0

                while (!outputDone && collectedMono16k.size < MAX_OUT_16K_SAMPLES && idleRounds < 2000) {
                    if (!inputDone) {
                        val inIdx = activeCodec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = activeCodec.getInputBuffer(inIdx)
                            if (inBuf != null) {
                                val sampleSize = extractor.readSampleData(inBuf, 0)
                                if (sampleSize < 0) {
                                    activeCodec.queueInputBuffer(
                                        inIdx,
                                        0,
                                        0,
                                        0L,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                    inputDone = true
                                } else {
                                    activeCodec.queueInputBuffer(
                                        inIdx,
                                        0,
                                        sampleSize,
                                        extractor.sampleTime.coerceAtLeast(0L),
                                        0
                                    )
                                    extractor.advance()
                                }
                            }
                        }
                    }

                    val outIdx = activeCodec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = activeCodec.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                srcSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            }
                        }
                        outIdx >= 0 -> {
                            idleRounds = 0
                            val outBuf = activeCodec.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val slice = outBuf.slice().order(ByteOrder.LITTLE_ENDIAN)

                                val decodedInterleaved: ShortArray = when (pcmEncoding) {
                                    AudioFormat.ENCODING_PCM_FLOAT -> {
                                        val floatCount = bufferInfo.size / 4
                                        ShortArray(floatCount) {
                                            (slice.float.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                                        }
                                    }
                                    else -> {
                                        val shortCount = bufferInfo.size / 2
                                        val arr = ShortArray(shortCount)
                                        slice.asShortBuffer().get(arr)
                                        arr
                                    }
                                }

                                val monoSrc = PcmResampler.downmixToMono(decodedInterleaved, srcChannels)
                                val mono16k = PcmResampler.resampleTo16kMono(monoSrc, srcSampleRate)
                                for (s in mono16k) {
                                    if (collectedMono16k.size >= MAX_OUT_16K_SAMPLES) break
                                    collectedMono16k.add(s)
                                }
                            }
                            val eos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            activeCodec.releaseOutputBuffer(outIdx, false)
                            if (eos) {
                                outputDone = true
                            }
                        }
                        else -> idleRounds++
                    }
                }

                if (collectedMono16k.isEmpty()) {
                    throw IllegalStateException("Decoded zero PCM samples from $displayName.")
                }

                val samples = ShortArray(collectedMono16k.size) { collectedMono16k[it] }
                val wavBytes = PcmResampler.encodeWav16kMono(samples)
                val durationMs = (samples.size * 1_000L) / AudioConstants.SAMPLE_RATE_HZ
                return DecodedAudio(
                    displayName = displayName,
                    wav16kMonoBytes = wavBytes,
                    durationMs = durationMs
                )
            }
        } finally {
            try {
                codec?.stop()
            } catch (_: Exception) {
            }
            try {
                codec?.release()
            } catch (_: Exception) {
            }
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: uri.lastPathSegment ?: "uploaded_call_audio"
        } catch (_: Exception) {
            "uploaded_call_audio"
        }
    }
}
