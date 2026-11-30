package com.watchdog.blockp

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object BlockerHeroScheduler {
    private const val PREFS_NAME = "blocker_hero_prefs"
    private const val KEY_ENABLED = "schedule_enabled"
    private const val KEY_NEXT_RUN_MS = "next_run_ms"
    private const val KEY_LAST_STATUS = "last_run_status"
    private const val RETRY_LOCKED_MS = 2 * 60 * 1000L

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit().putBoolean(KEY_ENABLED, enabled)
        if (enabled && prefs.getLong(KEY_NEXT_RUN_MS, 0L) <= 0L) {
            editor.putLong(KEY_NEXT_RUN_MS, computeNextRunMillis(System.currentTimeMillis()))
            editor.putString(KEY_LAST_STATUS, "Scheduled")
        }
        editor.apply()
    }

    fun getNextRunMillis(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_NEXT_RUN_MS, 0L)

    fun getLastStatus(context: Context): String =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_STATUS, "Not run yet") ?: "Not run yet"

    fun computeNextRunMillis(fromTimeMs: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = fromTimeMs
            add(Calendar.HOUR_OF_DAY, 23)
        }
        if (cal.get(Calendar.HOUR_OF_DAY) >= 12) {
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            if (cal.timeInMillis <= fromTimeMs) {
                cal.add(Calendar.DAY_OF_MONTH, 1)
            }
        }
        return cal.timeInMillis
    }

    fun isDeviceUnlocked(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return !km.isKeyguardLocked && pm.isInteractive
    }

    fun isDue(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!isEnabled(context)) return false
        val next = getNextRunMillis(context)
        return next > 0L && nowMs >= next
    }

    fun deferBecauseLocked(context: Context, nowMs: Long = System.currentTimeMillis()) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_NEXT_RUN_MS, nowMs + RETRY_LOCKED_MS)
            .putString(KEY_LAST_STATUS, "Phone locked — retrying in 2m / on unlock")
            .apply()
    }

    fun markCompletedAndScheduleNext(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val next = computeNextRunMillis(nowMs)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_NEXT_RUN_MS, next)
            .putString(KEY_LAST_STATUS, "Last reset: ${formatTime(nowMs)}")
            .apply()
    }

    fun formatTime(ms: Long): String {
        if (ms <= 0L) return "Not scheduled"
        val fmt = SimpleDateFormat("EEE MMM d, h:mm a", Locale.getDefault())
        return fmt.format(Date(ms))
    }
}
