package com.kaya.scamshield

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Sticky ForegroundService keeping on-device call analysis alive during active calls,
 * monitoring OS thermal throttling (API 29+), and exposing deterministic start/stop actions.
 */
class CallShieldForegroundService : Service() {

    private var powerManager: PowerManager? = null
    private var thermalListener: Any? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        registerThermalGuard()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START_LIVE
        val orchestrator = ShieldRuntime.get(this)

        when (action) {
            ACTION_START_LIVE -> {
                startForegroundCompat("Live Call Shield Active (100% On-Device)")
                orchestrator.startLiveMicShield()
            }
            ACTION_START_DEMO -> {
                val scenarioId = intent?.getStringExtra(EXTRA_SCENARIO_ID) ?: "scam_bank_otp"
                startForegroundCompat("Stage Demo Shield Active ($scenarioId)")
                orchestrator.startDeterministicDemo(scenarioId)
            }
            ACTION_STOP_AND_WIPE -> {
                orchestrator.stopAndWipeSession()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        unregisterThermalGuard()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundCompat(statusText: String) {
        val notification = buildStatusNotification(statusText)
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && hasMic) {
                startForeground(
                    STATUS_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(STATUS_NOTIFICATION_ID, notification)
            }
        } catch (_: Throwable) {
            // Allow simulator execution without crashing on Android 14+ if mic permission isn't granted yet
        }
    }

    private fun buildStatusNotification(statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, CallShieldForegroundService::class.java).apply { action = ACTION_STOP_AND_WIPE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, STATUS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield_launcher)
            .setContentTitle("Live Scam-Call Shield")
            .setContentText(statusText)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop & Wipe", stopIntent)
            .build()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(
                    STATUS_CHANNEL_ID,
                    "Scam Shield Status",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    ALERT_CHANNEL_ID,
                    "Scam Warning Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    enableVibration(true)
                }
            )
        }
    }

    private fun registerThermalGuard() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            powerManager = pm
            val listener = PowerManager.OnThermalStatusChangedListener { status ->
                val throttled = status >= PowerManager.THERMAL_STATUS_MODERATE
                ShieldRuntime.get(this).setThermalThrottle(throttled)
            }
            thermalListener = listener
            pm.addThermalStatusListener(listener)
        }
    }

    private fun unregisterThermalGuard() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val listener = thermalListener as? PowerManager.OnThermalStatusChangedListener ?: return
            powerManager?.removeThermalStatusListener(listener)
            thermalListener = null
        }
    }

    companion object {
        const val STATUS_CHANNEL_ID = "shield_status_channel"
        const val ALERT_CHANNEL_ID = "shield_alert_channel"
        const val STATUS_NOTIFICATION_ID = 4001

        const val ACTION_START_LIVE = "com.kaya.scamshield.action.START_LIVE"
        const val ACTION_START_DEMO = "com.kaya.scamshield.action.START_DEMO"
        const val ACTION_STOP_AND_WIPE = "com.kaya.scamshield.action.STOP_AND_WIPE"
        const val EXTRA_SCENARIO_ID = "scenario_id"

        fun startLive(context: Context) {
            val intent = Intent(context, CallShieldForegroundService::class.java).apply {
                action = ACTION_START_LIVE
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun startDemo(context: Context, scenarioId: String) {
            val intent = Intent(context, CallShieldForegroundService::class.java).apply {
                action = ACTION_START_DEMO
                putExtra(EXTRA_SCENARIO_ID, scenarioId)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopAndWipe(context: Context) {
            val intent = Intent(context, CallShieldForegroundService::class.java).apply {
                action = ACTION_STOP_AND_WIPE
            }
            context.startService(intent)
        }
    }
}
