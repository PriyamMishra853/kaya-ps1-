package com.kaya.scamshield

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat

enum class ProtectedProfileType(val label: String) {
    ELDERLY_PARENT("Elderly Parent"),
    CHILD("Child"),
    MYSELF("Myself")
}

data class GuardianConfig(
    val onboardingCompleted: Boolean = false,
    val profileType: ProtectedProfileType = ProtectedProfileType.ELDERLY_PARENT,
    val protectedPersonName: String = "",
    val guardianPhone: String = "",
    val autoSmsEnabled: Boolean = false
) {
    val isConfigured: Boolean
        get() = autoSmsEnabled && GuardianPhoneValidator.isValidIndianNumber(guardianPhone)
}

object GuardianPhoneValidator {
    private val CLEAN_RE = Regex("""[\s\-()]""")
    private val INDIAN_MOBILE_RE = Regex("""^(?:\+91)?[6-9]\d{9}$""")

    fun normalize(raw: String): String {
        val stripped = CLEAN_RE.replace(raw.trim(), "")
        return if (stripped.length == 10 && stripped[0] in '6'..'9' && stripped.all { it.isDigit() }) {
            "+91$stripped"
        } else {
            stripped
        }
    }

    fun isValidIndianNumber(raw: String): Boolean {
        val stripped = CLEAN_RE.replace(raw.trim(), "")
        return INDIAN_MOBILE_RE.matches(stripped)
    }
}

sealed interface GuardianSmsOutcome {
    data class Sent(val recipient: String, val message: String) : GuardianSmsOutcome
    data class FallbackLaunched(val recipient: String, val reason: String) : GuardianSmsOutcome
    data class Skipped(val reason: String) : GuardianSmsOutcome
}

/**
 * 100% Zero-Cloud offline cellular SMS alert dispatcher for Guardian Mode.
 * Never transmits raw audio or call transcripts — sends only a concise risk alert
 * with a strict 5-minute + per-call cooldown to prevent SMS flooding.
 */
class GuardianAlertManager(
    private val context: Context,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var lastSmsSentMs: Long = 0L

    @Volatile
    private var sentForCurrentSession: Boolean = false

    fun loadConfig(): GuardianConfig {
        val profileName = prefs.getString(KEY_PROFILE_TYPE, ProtectedProfileType.ELDERLY_PARENT.name)
        val profile = ProtectedProfileType.entries.firstOrNull { it.name == profileName }
            ?: ProtectedProfileType.ELDERLY_PARENT
        return GuardianConfig(
            onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING_DONE, false),
            profileType = profile,
            protectedPersonName = prefs.getString(KEY_PERSON_NAME, "") ?: "",
            guardianPhone = prefs.getString(KEY_GUARDIAN_PHONE, "") ?: "",
            autoSmsEnabled = prefs.getBoolean(KEY_AUTO_SMS, false)
        )
    }

    fun saveConfig(config: GuardianConfig) {
        val normalizedPhone = if (config.guardianPhone.isBlank()) "" else GuardianPhoneValidator.normalize(config.guardianPhone)
        prefs.edit()
            .putBoolean(KEY_ONBOARDING_DONE, true)
            .putString(KEY_PROFILE_TYPE, config.profileType.name)
            .putString(KEY_PERSON_NAME, config.protectedPersonName.trim())
            .putString(KEY_GUARDIAN_PHONE, normalizedPhone)
            .putBoolean(KEY_AUTO_SMS, config.autoSmsEnabled)
            .apply()
    }

    fun skipOnboarding() {
        prefs.edit()
            .putBoolean(KEY_ONBOARDING_DONE, true)
            .apply()
    }

    fun resetSessionCooldown() {
        sentForCurrentSession = false
    }

    fun hasSmsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun buildPrivacySafeMessage(config: GuardianConfig, threatSummary: String, isTest: Boolean = false): String {
        val owner = config.protectedPersonName.trim().ifEmpty {
            when (config.profileType) {
                ProtectedProfileType.ELDERLY_PARENT -> "your parent"
                ProtectedProfileType.CHILD -> "your child"
                ProtectedProfileType.MYSELF -> "this"
            }
        }
        val cleanCategory = summarizeCategory(threatSummary)
        return if (isTest) {
            "SCAMSHIELD TEST: Offline Guardian alert is active for $owner's phone. No audio or transcript is ever uploaded."
        } else {
            "SCAMSHIELD ALERT: A high-risk scam call ($cleanCategory) was just detected on $owner's phone. Please call or check on them immediately."
        }
    }

    fun maybeSendHighRiskAlert(threatSummary: String): GuardianSmsOutcome {
        val config = loadConfig()
        if (!config.autoSmsEnabled) {
            return GuardianSmsOutcome.Skipped("Guardian auto-SMS disabled")
        }
        if (!GuardianPhoneValidator.isValidIndianNumber(config.guardianPhone)) {
            return GuardianSmsOutcome.Skipped("Invalid guardian phone number")
        }
        if (sentForCurrentSession) {
            return GuardianSmsOutcome.Skipped("Already alerted guardian for this call")
        }
        val now = wallClockMs()
        if (lastSmsSentMs > 0L && (now - lastSmsSentMs) < COOLDOWN_MS) {
            return GuardianSmsOutcome.Skipped("Guardian SMS cooldown active")
        }

        val recipient = GuardianPhoneValidator.normalize(config.guardianPhone)
        val body = buildPrivacySafeMessage(config, threatSummary, isTest = false)
        return dispatchOfflineSms(recipient, body, updateCooldown = true)
    }

    fun sendTestAlert(config: GuardianConfig = loadConfig()): GuardianSmsOutcome {
        if (!GuardianPhoneValidator.isValidIndianNumber(config.guardianPhone)) {
            return GuardianSmsOutcome.Skipped("Enter a valid 10-digit Indian mobile number first")
        }
        val recipient = GuardianPhoneValidator.normalize(config.guardianPhone)
        val body = buildPrivacySafeMessage(config, "Authority / OTP Test", isTest = true)
        return dispatchOfflineSms(recipient, body, updateCooldown = false)
    }

    private fun dispatchOfflineSms(recipient: String, body: String, updateCooldown: Boolean): GuardianSmsOutcome {
        if (hasSmsPermission()) {
            try {
                val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.getSystemService(SmsManager::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    SmsManager.getDefault()
                }
                if (smsManager != null) {
                    val parts = smsManager.divideMessage(body)
                    if (parts.size > 1) {
                        smsManager.sendMultipartTextMessage(recipient, null, parts, null, null)
                    } else {
                        smsManager.sendTextMessage(recipient, null, body, null, null)
                    }
                    if (updateCooldown) {
                        lastSmsSentMs = wallClockMs()
                        sentForCurrentSession = true
                    }
                    return GuardianSmsOutcome.Sent(recipient, body)
                }
            } catch (_: Throwable) {
                // Fall through to pre-filled offline SMS composer intent
            }
        }

        return try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$recipient")).apply {
                putExtra("sms_body", body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            if (updateCooldown) {
                lastSmsSentMs = wallClockMs()
                sentForCurrentSession = true
            }
            GuardianSmsOutcome.FallbackLaunched(
                recipient = recipient,
                reason = if (hasSmsPermission()) "Cellular SmsManager unavailable — opened SMS app" else "SMS permission not granted — opened pre-filled SMS"
            )
        } catch (t: Throwable) {
            GuardianSmsOutcome.Skipped("SMS unavailable: ${t.message ?: "no SMS handler"}")
        }
    }

    private fun summarizeCategory(reason: String): String {
        val r = reason.lowercase()
        return when {
            "digital arrest" in r || "cbi" in r || "police" in r || "warrant" in r -> "Authority / Digital Arrest threat"
            "anydesk" in r || "teamviewer" in r || "quicksupport" in r || "screen" in r -> "Screen-Share / Remote App trap"
            "otp" in r || "pin" in r || "cvv" in r || "kyc" in r -> "Authority / OTP threat"
            "drugs" in r || "parcel" in r || "customs" in r || "courier" in r -> "Fake Courier / Seizure threat"
            "upi" in r || "deposit" in r || "transfer" in r -> "Coerced UPI / Transfer demand"
            else -> "High-Risk Scam threat"
        }
    }

    companion object {
        private const val PREFS_NAME = "guardian_prefs"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val KEY_PROFILE_TYPE = "profile_type"
        private const val KEY_PERSON_NAME = "person_name"
        private const val KEY_GUARDIAN_PHONE = "guardian_phone"
        private const val KEY_AUTO_SMS = "auto_sms_enabled"
        private const val COOLDOWN_MS = 5 * 60_000L
    }
}
