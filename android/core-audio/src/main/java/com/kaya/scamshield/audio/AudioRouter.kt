package com.kaya.scamshield.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/**
 * Routes call audio to the built-in speakerphone during Live Call Shield sessions
 * so AudioRecord can acoustically capture both sides without privileged VOICE_CALL access.
 */
class AudioRouter(context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var previousSpeakerState: Boolean = false
    private var routingActive: Boolean = false

    fun enableSpeakerphone(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val speaker = audioManager.availableCommunicationDevices
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                if (speaker != null) {
                    routingActive = audioManager.setCommunicationDevice(speaker)
                    routingActive
                } else {
                    false
                }
            } else {
                @Suppress("DEPRECATION")
                previousSpeakerState = audioManager.isSpeakerphoneOn
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = true
                routingActive = true
                true
            }
        } catch (_: SecurityException) {
            false
        }
    }

    fun restoreRouting() {
        if (!routingActive) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = previousSpeakerState
            }
        } catch (_: Exception) {
            // Best-effort audio routing restore
        } finally {
            routingActive = false
        }
    }
}
