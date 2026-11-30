package com.watchdog.blockp

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class AccessibilityNotificationGuardService : NotificationListenerService() {

    companion object {
        private val SYSTEM_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.google.android.gms"
        )
        private val ACCESSIBILITY_KEYWORDS = listOf(
            "accessibility",
            "full control",
            "control your device",
            "view and control",
            "tap to turn off",
            "tap to manage",
            "permission",
            "assistive"
        )
        private const val SNOOZE_DURATION_MS = 24 * 60 * 60 * 1000L
        private const val SHIELD_RELEASE_DELAY_MS = 1_200L

        fun isEnabled(context: Context): Boolean {
            val cn = ComponentName(context, AccessibilityNotificationGuardService::class.java)
            val flat = cn.flattenToString()
            val shortFlat = cn.flattenToShortString()
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ).orEmpty()
            return enabled.split(":").any {
                val trimmed = it.trim()
                trimmed == flat || trimmed == shortFlat
            }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            activeNotifications?.forEach { inspectAndDismiss(it) }
        } catch (_: Exception) {
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        inspectAndDismiss(sbn)
    }

    private fun inspectAndDismiss(sbn: StatusBarNotification) {
        val pkg = sbn.packageName.orEmpty()
        val isSystemSource = pkg in SYSTEM_PACKAGES ||
            pkg.startsWith("com.android.") ||
            pkg.startsWith("com.samsung.") ||
            pkg.startsWith("com.miui.")
        if (!isSystemSource) return

        val target = AccessibilityMonitor.findTargetStatus(this) ?: return
        if (!target.enabledInSettings) return

        val notif = sbn.notification ?: return
        val extras = notif.extras ?: return

        val parts = mutableListOf<String>()
        listOf(
            Notification.EXTRA_TITLE,
            Notification.EXTRA_TITLE_BIG,
            Notification.EXTRA_TEXT,
            Notification.EXTRA_BIG_TEXT,
            Notification.EXTRA_SUB_TEXT,
            Notification.EXTRA_SUMMARY_TEXT,
            Notification.EXTRA_INFO_TEXT
        ).forEach { key ->
            extras.getCharSequence(key)?.toString()?.let { parts.add(it) }
        }
        extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { line ->
            parts.add(line.toString())
        }
        notif.tickerText?.toString()?.let { parts.add(it) }
        val channelId = notif.channelId.orEmpty().lowercase()
        val combined = parts.joinToString(" ").lowercase()

        val mentionsBlockP = combined.contains("blockp") ||
            combined.contains("blocking sites") ||
            combined.contains(target.label.lowercase()) ||
            combined.contains(AccessibilityMonitor.TARGET_PACKAGE)

        val isAccessibilityAlert = channelId.contains("accessibility") ||
            ACCESSIBILITY_KEYWORDS.any { combined.contains(it) }

        if (mentionsBlockP && isAccessibilityAlert) {
            RecoveryOverlayManager.show(
                this,
                "Dismissing BlockP accessibility alert…",
                isTestMode = false
            )
            try {
                try {
                    cancelNotification(sbn.key)
                } catch (_: Exception) {
                }
                try {
                    snoozeNotification(sbn.key, SNOOZE_DURATION_MS)
                } catch (_: Exception) {
                }
            } finally {
                mainHandler.postDelayed({
                    if (!WatchdogAccessibilityService.isBusy()) {
                        RecoveryOverlayManager.hide(applicationContext)
                    }
                }, SHIELD_RELEASE_DELAY_MS)
            }
        }
    }
}
