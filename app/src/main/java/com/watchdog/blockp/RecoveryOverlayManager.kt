package com.watchdog.blockp

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

object RecoveryOverlayManager {
    private const val FAILSAFE_TIMEOUT_MS = 30_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private var overlayView: View? = null
    private var statusTextView: TextView? = null
    private var countdownTextView: TextView? = null
    private var cancelButton: Button? = null
    private var shownAtMs: Long = 0L

    private val tickerRunnable = object : Runnable {
        override fun run() {
            val elapsed = System.currentTimeMillis() - shownAtMs
            val remainingSec = ((FAILSAFE_TIMEOUT_MS - elapsed) / 1000L).coerceAtLeast(0L)
            countdownTextView?.text = "Auto-release failsafe in ${remainingSec}s"
            if (elapsed >= FAILSAFE_TIMEOUT_MS) {
                hideInternal()
            } else if (overlayView != null) {
                mainHandler.postDelayed(this, 500L)
            }
        }
    }

    private val failsafeRunnable = Runnable {
        hideInternal()
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show(
        context: Context,
        message: String = "Updating protection…",
        isTestMode: Boolean = false
    ) {
        val appCtx = context.applicationContext
        mainHandler.post {
            if (!Settings.canDrawOverlays(appCtx)) return@post
            if (overlayView != null) {
                statusTextView?.text = message
                cancelButton?.visibility = if (isTestMode) View.VISIBLE else View.GONE
                return@post
            }

            try {
                val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager

                val container = LinearLayout(appCtx).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setBackgroundColor(Color.parseColor("#FF0B0D12"))
                    setPadding(64, 64, 64, 64)
                    isClickable = true
                    isFocusable = false
                    setOnTouchListener { _, _ -> true }
                }

                val title = TextView(appCtx).apply {
                    text = if (isTestMode) "Watchdog (Test Mode)" else "Watchdog Active"
                    setTextColor(Color.WHITE)
                    textSize = 22f
                    gravity = Gravity.CENTER
                }

                val status = TextView(appCtx).apply {
                    text = message
                    setTextColor(Color.parseColor("#CBD5E1"))
                    textSize = 15f
                    gravity = Gravity.CENTER
                    setPadding(0, 24, 0, 16)
                }

                val countdown = TextView(appCtx).apply {
                    text = "Auto-release failsafe in 30s"
                    setTextColor(Color.parseColor("#94A3B8"))
                    textSize = 13f
                    gravity = Gravity.CENTER
                }

                val btnCancel = Button(appCtx).apply {
                    text = "Cancel Test"
                    visibility = if (isTestMode) View.VISIBLE else View.GONE
                    setPadding(48, 24, 48, 24)
                    setOnClickListener {
                        WatchdogAccessibilityService.cancelAll(appCtx)
                    }
                }

                val btnParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = 48
                }

                container.addView(title)
                container.addView(status)
                container.addView(countdown)
                container.addView(btnCancel, btnParams)

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                    PixelFormat.OPAQUE
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                }

                wm.addView(container, params)
                overlayView = container
                statusTextView = status
                countdownTextView = countdown
                cancelButton = btnCancel
                shownAtMs = System.currentTimeMillis()

                mainHandler.removeCallbacks(failsafeRunnable)
                mainHandler.removeCallbacks(tickerRunnable)
                mainHandler.postDelayed(failsafeRunnable, FAILSAFE_TIMEOUT_MS)
                mainHandler.post(tickerRunnable)
            } catch (_: Exception) {
                hideInternal()
            }
        }
    }

    fun updateStatus(message: String) {
        mainHandler.post {
            statusTextView?.text = message
        }
    }

    fun hide(context: Context) {
        mainHandler.post {
            hideInternal(context.applicationContext)
        }
    }

    private fun hideInternal(appCtx: Context? = null) {
        mainHandler.removeCallbacks(failsafeRunnable)
        mainHandler.removeCallbacks(tickerRunnable)
        val view = overlayView ?: return
        try {
            val ctx = appCtx ?: view.context
            val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.removeViewImmediate(view)
        } catch (_: Exception) {
        } finally {
            overlayView = null
            statusTextView = null
            countdownTextView = null
            cancelButton = null
        }
    }
}
