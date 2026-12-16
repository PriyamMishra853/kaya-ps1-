package com.kaya.scamshield

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Assistive AccessibilityService authorizing Android 10+ concurrent capture via
 * AudioSource.VOICE_RECOGNITION for real-time offline call scam captions/alerts.
 * Performs zero screen scraping (`canRetrieveWindowContent = false`).
 */
class ScamShieldAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally unused: this service is strictly for assistive audio concurrency.
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        _isConnected.value = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        _isConnected.value = false
        super.onDestroy()
    }

    companion object {
        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        fun isEnabledInSystem(context: Context): Boolean {
            if (_isConnected.value) return true
            return try {
                val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
                    ?: return false
                val target = ComponentName(context, ScamShieldAccessibilityService::class.java)
                val enabledList = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                enabledList.any { info ->
                    val si = info.resolveInfo?.serviceInfo ?: return@any false
                    si.packageName == target.packageName && si.name == target.className
                }
            } catch (_: Throwable) {
                false
            }
        }
    }
}
