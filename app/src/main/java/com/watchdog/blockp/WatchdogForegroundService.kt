package com.watchdog.blockp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import androidx.core.app.NotificationCompat

class WatchdogForegroundService : Service() {

    companion object {
        private const val CHANNEL_ID = "blockp_watchdog_channel"
        private const val NOTIF_ID = 1001
        private const val CHECK_INTERVAL_MS = 10_000L
        private const val RECOVERY_COOLDOWN_MS = 45_000L

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, WatchdogForegroundService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WatchdogForegroundService::class.java))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var lastRecoveryAttemptMs = 0L

    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_USER_PRESENT) {
                checkBlockerHeroSchedule()
            }
        }
    }

    private val checkRunnable = object : Runnable {
        override fun run() {
            checkTargetService()
            checkBlockerHeroSchedule()
            handler.postDelayed(this, CHECK_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification("Monitoring BlockP & BlockerHero..."))
        registerReceiver(unlockReceiver, IntentFilter(Intent.ACTION_USER_PRESENT))
        handler.post(checkRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacks(checkRunnable)
        try {
            unregisterReceiver(unlockReceiver)
        } catch (_: Exception) {
        }
        RecoveryOverlayManager.hide(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun checkTargetService() {
        val status = AccessibilityMonitor.findTargetStatus(this)
        if (status == null) {
            updateNotification("com.blocking.sites not installed")
            return
        }

        if (status.enabledInSettings && !status.binderAlive) {
            val now = System.currentTimeMillis()
            if (now - lastRecoveryAttemptMs >= RECOVERY_COOLDOWN_MS) {
                lastRecoveryAttemptMs = now
                updateNotification("Binder dropped for ${status.label}! Recovering...")
                triggerRecovery(status)
            }
        } else if (status.enabledInSettings && status.binderAlive) {
            updateNotification("${status.label}: Active (binder alive)")
        } else {
            updateNotification("${status.label}: Disabled in Settings")
        }
    }

    private fun checkBlockerHeroSchedule() {
        if (WatchdogAccessibilityService.isBusy()) return
        if (!BlockerHeroScheduler.isDue(this)) return

        if (!BlockerHeroScheduler.isDeviceUnlocked(this)) {
            BlockerHeroScheduler.deferBecauseLocked(this)
            return
        }

        val launchIntent = packageManager.getLaunchIntentForPackage(BlockerHeroMacroStore.BLOCKER_HERO_PACKAGE)
        if (launchIntent == null) return

        val steps = BlockerHeroMacroStore.getSteps(this)
        if (steps.isEmpty()) return

        BlockerHeroScheduler.markCompletedAndScheduleNext(this)
        RecoveryOverlayManager.show(this, "Updating protection…", isTestMode = false)
        WatchdogAccessibilityService.armBlockerHeroMacro(steps, testMode = false)
        handler.postDelayed({
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            startActivity(launchIntent)
        }, 150L)
    }

    private fun triggerRecovery(status: ServiceStatus) {
        if (AccessibilityMonitor.hasWriteSecureSettings(this)) {
            Thread {
                AccessibilityMonitor.toggleViaSecureSettings(this, status.componentName)
            }.start()
            return
        }

        RecoveryOverlayManager.show(
            this,
            "Restarting ${status.label} accessibility service…",
            isTestMode = false
        )
        WatchdogAccessibilityService.armRecovery(status.label, status.packageName)

        val settingsIntent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        startActivity(settingsIntent)
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "BlockP Watchdog",
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("BlockP Watchdog")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(text))
    }
}
