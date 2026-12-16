package com.kaya.scamshield

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat

/**
 * Displays high-visibility SYSTEM_ALERT_WINDOW scam warnings over any active call/app,
 * falling back cleanly to High-Priority Heads-Up Notifications if overlay permission is absent.
 *
 * Updates the displayed alert title & 1-line explanation in place whenever new scam cues
 * appear, while throttling duplicate haptic/audio feedback.
 */
class ScamAlertOverlayManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var overlayView: View? = null
    private var overlayTitleView: TextView? = null
    private var overlayReasonView: TextView? = null
    private var overlayLatencyView: TextView? = null

    @Volatile
    private var lastFeedbackTime = 0L
    @Volatile
    private var lastAlertTitle: String? = null
    @Volatile
    private var lastAlertReason: String? = null

    fun showScamWarning(
        oneLineReason: String,
        latencyMs: Long?,
        alertTitle: String = DEFAULT_ALERT_TITLE,
        onDismiss: () -> Unit = {}
    ) {
        val now = System.currentTimeMillis()
        val isShowing = overlayView != null
        val titleChanged = alertTitle != lastAlertTitle
        val reasonChanged = oneLineReason != lastAlertReason

        // Always update the visible warning immediately when the threat or 1-line reason changes.
        // Only suppress duplicate buzz/beep within the 2.5s feedback cooldown when already showing.
        val shouldBuzz = !isShowing || titleChanged ||
            (reasonChanged && (now - lastFeedbackTime) >= FEEDBACK_COOLDOWN_MS)

        if (shouldBuzz) {
            lastFeedbackTime = now
            triggerHapticAndTone()
        }

        if (isShowing && !titleChanged && !reasonChanged && (now - lastFeedbackTime) < FEEDBACK_COOLDOWN_MS) {
            return
        }

        lastAlertTitle = alertTitle
        lastAlertReason = oneLineReason

        if (Settings.canDrawOverlays(context)) {
            mainHandler.post {
                attachOrUpdateOverlay(alertTitle, oneLineReason, latencyMs, onDismiss)
            }
        } else if (!isShowing || titleChanged || reasonChanged) {
            postHeadsUpNotification(alertTitle, oneLineReason, latencyMs)
        }
    }

    fun dismiss() {
        lastFeedbackTime = 0L
        lastAlertTitle = null
        lastAlertReason = null
        mainHandler.post {
            overlayView?.let { view ->
                try {
                    windowManager.removeViewImmediate(view)
                } catch (_: Exception) {
                } finally {
                    overlayView = null
                    overlayTitleView = null
                    overlayReasonView = null
                    overlayLatencyView = null
                }
            }
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(ALERT_NOTIFICATION_ID)
    }

    private fun attachOrUpdateOverlay(
        alertTitle: String,
        oneLineReason: String,
        latencyMs: Long?,
        onDismiss: () -> Unit
    ) {
        val existingTitle = overlayTitleView
        val existingReason = overlayReasonView
        val existingLatency = overlayLatencyView
        if (overlayView != null && existingTitle != null && existingReason != null) {
            existingTitle.text = alertTitle
            existingReason.text = oneLineReason
            if (existingLatency != null) {
                if (latencyMs != null) {
                    existingLatency.text = "${latencyMs}ms"
                    existingLatency.visibility = View.VISIBLE
                } else {
                    existingLatency.visibility = View.GONE
                }
            }
            return
        }

        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#B91C1C"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(2), Color.parseColor("#FCA5A5"))
            }
            elevation = dp(10).toFloat()
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleView = TextView(context).apply {
            text = alertTitle
            setTextColor(Color.WHITE)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerRow.addView(titleView)

        val latencyPill = TextView(context).apply {
            text = if (latencyMs != null) "${latencyMs}ms" else ""
            setTextColor(Color.parseColor("#7F1D1D"))
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FEE2E2"))
                cornerRadius = dp(10).toFloat()
            }
            visibility = if (latencyMs != null) View.VISIBLE else View.GONE
        }
        headerRow.addView(latencyPill)
        card.addView(headerRow)

        val reasonView = TextView(context).apply {
            text = oneLineReason
            setTextColor(Color.parseColor("#FEF2F2"))
            textSize = 13.5f
            setPadding(0, dp(6), 0, dp(10))
        }
        card.addView(reasonView)

        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }

        val openAppBtn = Button(context).apply {
            text = "Open Shield"
            setTextColor(Color.parseColor("#7F1D1D"))
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(8).toFloat()
            }
            setPadding(dp(12), dp(4), dp(12), dp(4))
            setOnClickListener {
                val launchIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                context.startActivity(launchIntent)
                dismiss()
            }
        }

        val dismissBtn = Button(context).apply {
            text = "Dismiss"
            setTextColor(Color.WHITE)
            textSize = 12f
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#7F1D1D"))
                cornerRadius = dp(8).toFloat()
            }
            setPadding(dp(12), dp(4), dp(12), dp(4))
            setOnClickListener {
                dismiss()
                onDismiss()
            }
        }

        val spacer = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(8), 1)
        }
        actionRow.addView(openAppBtn)
        actionRow.addView(spacer)
        actionRow.addView(dismissBtn)
        card.addView(actionRow)

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val windowFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            windowFlags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(42)
            horizontalMargin = 0.03f
        }

        try {
            windowManager.addView(card, params)
            overlayView = card
            overlayTitleView = titleView
            overlayReasonView = reasonView
            overlayLatencyView = latencyPill
        } catch (_: Exception) {
            postHeadsUpNotification(alertTitle, oneLineReason, latencyMs)
        }
    }

    private fun postHeadsUpNotification(alertTitle: String, oneLineReason: String, latencyMs: Long?) {
        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val suffix = if (latencyMs != null) " (${latencyMs}ms)" else ""
        val notification = NotificationCompat.Builder(context, CallShieldForegroundService.ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("$alertTitle$suffix")
            .setContentText(oneLineReason)
            .setStyle(NotificationCompat.BigTextStyle().bigText(oneLineReason))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(ALERT_NOTIFICATION_ID, notification)
    }

    private fun triggerHapticAndTone() {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (vibrator.hasVibrator()) {
                vibrator.vibrate(
                    VibrationEffect.createWaveform(longArrayOf(0L, 180L, 90L, 240L), -1)
                )
            }
        } catch (_: Exception) {
        }

        try {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 260)
            mainHandler.postDelayed({
                try {
                    tone.release()
                } catch (_: Exception) {
                }
            }, 350L)
        } catch (_: Exception) {
        }
    }

    companion object {
        const val ALERT_NOTIFICATION_ID = 4002
        private const val FEEDBACK_COOLDOWN_MS = 2_500L
        private const val DEFAULT_ALERT_TITLE = "SCAM ALERT — HIGH-RISK FRAUD DETECTED"
    }
}
