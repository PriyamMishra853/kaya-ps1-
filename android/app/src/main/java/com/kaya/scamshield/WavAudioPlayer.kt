package com.kaya.scamshield

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.kaya.scamshield.audio.AudioConstants
import com.kaya.scamshield.audio.WavParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.InputStream

/**
 * Optional local AudioTrack playback during Deterministic Stage Demo mode
 * so judges can hear audio playback while PCM streams through the shield pipeline.
 */
class WavAudioPlayer {
    private var playJob: Job? = null
    private var track: AudioTrack? = null

    fun playAsync(scope: CoroutineScope, streamProvider: () -> InputStream) {
        stop()
        playJob = scope.launch(Dispatchers.IO) {
            val parsed = try {
                streamProvider().use { WavParser.parse(it) }
            } catch (_: Exception) {
                return@launch
            }

            val minBuf = AudioTrack.getMinBufferSize(
                AudioConstants.SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(AudioConstants.SAMPLE_RATE_HZ)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(minBuf)
                .build()

            track = audioTrack
            try {
                audioTrack.play()
                var offset = 0
                val chunk = 1024
                while (isActive && offset < parsed.pcmSamples.size) {
                    val count = minOf(chunk, parsed.pcmSamples.size - offset)
                    audioTrack.write(parsed.pcmSamples, offset, count)
                    offset += count
                }
            } catch (_: Exception) {
                // Best-effort playback
            } finally {
                releaseTrack()
            }
        }
    }

    fun stop() {
        playJob?.cancel()
        playJob = null
        releaseTrack()
    }

    private fun releaseTrack() {
        try {
            track?.let {
                if (it.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    it.stop()
                }
                it.release()
            }
        } catch (_: Exception) {
        } finally {
            track = null
        }
    }
}
