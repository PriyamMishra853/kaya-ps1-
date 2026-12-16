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
            // NOTE: Intentionally do NOT alter audioManager.mode so active telecom calls
            // are never disrupted or muted by third-party routing requests.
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

    fun isSpeakerphoneActive(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.communicationDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn
            }
        } catch (_: Exception) {
            false
        }
    }

    fun isInCallMode(): Boolean {
        return try {
            val m = audioManager.mode
            m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION
        } catch (_: Exception) {
            false
        }
    }

    fun currentAudioMode(): Int {
        return try {
            audioManager.mode
        } catch (_: Exception) {
            AudioManager.MODE_NORMAL
        }
    }

    fun audioModeLabel(): String {
        return when (currentAudioMode()) {
            AudioManager.MODE_IN_CALL -> "IN_CALL (SIM)"
            AudioManager.MODE_IN_COMMUNICATION -> "IN_COMM (VoIP)"
            AudioManager.MODE_RINGTONE -> "RINGTONE"
            else -> "NORMAL"
        }
    }

    fun isExternalHeadsetConnected(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { dev ->
                    dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && dev.type == AudioDeviceInfo.TYPE_USB_HEADSET) ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
                }
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun registerRecordingCallback(callback: AudioManager.AudioRecordingCallback) {
        try {
            audioManager.registerAudioRecordingCallback(callback, null)
        } catch (_: Exception) {
        }
    }

    fun unregisterRecordingCallback(callback: AudioManager.AudioRecordingCallback) {
        try {
            audioManager.unregisterAudioRecordingCallback(callback)
        } catch (_: Exception) {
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
