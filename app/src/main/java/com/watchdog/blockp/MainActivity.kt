package com.watchdog.blockp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvTargetStatus: TextView
    private lateinit var tvServicesList: TextView
    private lateinit var tvKeywordStatus: TextView
    private lateinit var tvBlockerHeroSchedule: TextView
    private lateinit var tvMacroSteps: TextView
    private lateinit var btnToggleWatchdog: Button
    private lateinit var btnToggleKeywordGuard: Button
    private lateinit var btnToggleHeroSchedule: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvTargetStatus = findViewById(R.id.tvTargetStatus)
        tvServicesList = findViewById(R.id.tvServicesList)
        tvKeywordStatus = findViewById(R.id.tvKeywordStatus)
        tvBlockerHeroSchedule = findViewById(R.id.tvBlockerHeroSchedule)
        tvMacroSteps = findViewById(R.id.tvMacroSteps)
        btnToggleWatchdog = findViewById(R.id.btnToggleWatchdog)
        btnToggleKeywordGuard = findViewById(R.id.btnToggleKeywordGuard)
        btnToggleHeroSchedule = findViewById(R.id.btnToggleHeroSchedule)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }

        btnToggleWatchdog.setOnClickListener {
            if (WatchdogForegroundService.isRunning) {
                WatchdogForegroundService.stop(this)
            } else {
                WatchdogForegroundService.start(this)
            }
            refreshStatus()
        }

        findViewById<Button>(R.id.btnRefresh).setOnClickListener {
            refreshStatus()
        }

        findViewById<Button>(R.id.btnGrantOverlay).setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        findViewById<Button>(R.id.btnAccessibilitySettings).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        findViewById<Button>(R.id.btnNotificationAccess).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        findViewById<Button>(R.id.btnTestRecover).setOnClickListener {
            val target = AccessibilityMonitor.findTargetStatus(this)
            if (target != null && AccessibilityMonitor.hasWriteSecureSettings(this)) {
                Thread {
                    AccessibilityMonitor.toggleViaSecureSettings(this, target.componentName)
                    runOnUiThread { refreshStatus() }
                }.start()
            } else {
                val label = target?.label ?: "BlockP"
                RecoveryOverlayManager.show(
                    this,
                    "Testing recovery for $label…",
                    isTestMode = true
                )
                WatchdogAccessibilityService.armRecovery(
                    label,
                    AccessibilityMonitor.TARGET_PACKAGE,
                    testMode = true
                )
                startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }

        btnToggleKeywordGuard.setOnClickListener {
            KeywordFilterStore.setEnabled(this, !KeywordFilterStore.isEnabled(this))
            refreshStatus()
        }

        findViewById<Button>(R.id.btnEditBlocklist).setOnClickListener {
            showKeywordEditorDialog(
                title = "Blocked Keywords (one per line or comma-separated)",
                initial = KeywordFilterStore.getBlocklistRaw(this)
            ) { updated ->
                KeywordFilterStore.setBlocklistRaw(this, updated)
                refreshStatus()
            }
        }

        findViewById<Button>(R.id.btnEditWhitelist).setOnClickListener {
            showKeywordEditorDialog(
                title = "Whitelisted Keywords / Packages",
                initial = KeywordFilterStore.getWhitelistRaw(this)
            ) { updated ->
                KeywordFilterStore.setWhitelistRaw(this, updated)
                refreshStatus()
            }
        }

        btnToggleHeroSchedule.setOnClickListener {
            val nextEnabled = !BlockerHeroScheduler.isEnabled(this)
            BlockerHeroScheduler.setEnabled(this, nextEnabled)
            if (nextEnabled && !WatchdogForegroundService.isRunning) {
                WatchdogForegroundService.start(this)
            }
            refreshStatus()
        }

        findViewById<Button>(R.id.btnTestHeroMacro).setOnClickListener {
            val launchIntent = packageManager.getLaunchIntentForPackage(BlockerHeroMacroStore.BLOCKER_HERO_PACKAGE)
            if (launchIntent == null) {
                Toast.makeText(this, "BlockerHero (com.blockerhero) is not installed", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val steps = BlockerHeroMacroStore.getSteps(this)
            RecoveryOverlayManager.show(this, "Testing BlockerHero macro…", isTestMode = true)
            WatchdogAccessibilityService.armBlockerHeroMacro(steps, testMode = true)
            Handler(Looper.getMainLooper()).postDelayed({
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                startActivity(launchIntent)
            }, 150L)
        }

        findViewById<Button>(R.id.btnAddMacroStep).setOnClickListener {
            showAddStepDialog()
        }

        findViewById<Button>(R.id.btnClearMacro).setOnClickListener {
            BlockerHeroMacroStore.clearSteps(this)
            refreshStatus()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun showKeywordEditorDialog(title: String, initial: String, onSave: (String) -> Unit) {
        val input = EditText(this).apply {
            setText(initial)
            hint = "Enter keywords separated by new lines or commas"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 4
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                onSave(input.text.toString())
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showAddStepDialog() {
        val options = arrayOf(
            "Click Text (e.g. Reset, Anti-Uninstall)",
            "Tap Screen Coordinate (X%, Y%)",
            "Scroll Down",
            "Scroll Up",
            "Wait (ms)"
        )
        AlertDialog.Builder(this)
            .setTitle("Add BlockerHero Macro Step")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> promptTextStep()
                    1 -> promptTapPercentStep()
                    2 -> {
                        BlockerHeroMacroStore.addStep(this, MacroStep(MacroStepType.SCROLL_DOWN))
                        refreshStatus()
                    }
                    3 -> {
                        BlockerHeroMacroStore.addStep(this, MacroStep(MacroStepType.SCROLL_UP))
                        refreshStatus()
                    }
                    4 -> promptWaitStep()
                }
            }
            .show()
    }

    private fun promptTextStep() {
        val input = EditText(this).apply { hint = "Exact or partial button text" }
        AlertDialog.Builder(this)
            .setTitle("Click Text")
            .setView(input)
            .setPositiveButton("Add") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isNotEmpty()) {
                    BlockerHeroMacroStore.addStep(this, MacroStep(MacroStepType.CLICK_TEXT, textQuery = text))
                    refreshStatus()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun promptTapPercentStep() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
        }
        val etX = EditText(this).apply { hint = "X % (0-100, e.g. 50)" }
        val etY = EditText(this).apply { hint = "Y % (0-100, e.g. 80)" }
        layout.addView(etX)
        layout.addView(etY)

        AlertDialog.Builder(this)
            .setTitle("Tap Screen Coordinate (%)")
            .setView(layout)
            .setPositiveButton("Add") { _, _ ->
                val x = etX.text.toString().toFloatOrNull()?.coerceIn(0f, 100f) ?: 50f
                val y = etY.text.toString().toFloatOrNull()?.coerceIn(0f, 100f) ?: 50f
                BlockerHeroMacroStore.addStep(this, MacroStep(MacroStepType.TAP_PERCENT, xPercent = x, yPercent = y))
                refreshStatus()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun promptWaitStep() {
        val input = EditText(this).apply { hint = "Milliseconds (e.g. 1000)" }
        AlertDialog.Builder(this)
            .setTitle("Wait Delay (ms)")
            .setView(input)
            .setPositiveButton("Add") { _, _ ->
                val ms = input.text.toString().toLongOrNull()?.coerceIn(100L, 15000L) ?: 800L
                BlockerHeroMacroStore.addStep(this, MacroStep(MacroStepType.WAIT_MS, delayMs = ms))
                refreshStatus()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun refreshStatus() {
        btnToggleWatchdog.text = if (WatchdogForegroundService.isRunning) {
            "Stop Watchdog"
        } else {
            "Start Watchdog"
        }

        val target = AccessibilityMonitor.findTargetStatus(this)
        val overlayGranted = Settings.canDrawOverlays(this)
        val notifGuardGranted = AccessibilityNotificationGuardService.isEnabled(this)
        val adbGranted = AccessibilityMonitor.hasWriteSecureSettings(this)

        val targetText = buildString {
            if (target == null) {
                appendLine("Target (com.blocking.sites): NOT INSTALLED")
            } else {
                appendLine("Target: ${target.label} (${target.packageName})")
                appendLine("State: ${target.stateLabel}")
            }
            appendLine("Overlay permission: ${if (overlayGranted) "GRANTED" else "NEEDED"}")
            appendLine("Notification Guard: ${if (notifGuardGranted) "GRANTED" else "NEEDED"}")
            append("ADB WRITE_SECURE_SETTINGS: ${if (adbGranted) "GRANTED (silent)" else "NOT GRANTED (UI)"}")
        }
        tvTargetStatus.text = targetText

        val kwEnabled = KeywordFilterStore.isEnabled(this)
        btnToggleKeywordGuard.text = if (kwEnabled) "Disable Screen Keyword Guard" else "Enable Screen Keyword Guard"
        val blockCount = KeywordFilterStore.getBlocklist(this).size
        val whiteCount = KeywordFilterStore.getWhitelist(this).size
        tvKeywordStatus.text = "Screen Guard: ${if (kwEnabled) "ENABLED" else "DISABLED"} | Blocklist: $blockCount | Whitelist: $whiteCount"

        val heroEnabled = BlockerHeroScheduler.isEnabled(this)
        btnToggleHeroSchedule.text = if (heroEnabled) "Disable 23h Reset" else "Enable 23h Reset"
        val nextRun = BlockerHeroScheduler.formatTime(BlockerHeroScheduler.getNextRunMillis(this))
        val lastStatus = BlockerHeroScheduler.getLastStatus(this)
        tvBlockerHeroSchedule.text = "23h Auto-Reset: ${if (heroEnabled) "ENABLED" else "DISABLED"}\nNext run: $nextRun\n$lastStatus"

        val steps = BlockerHeroMacroStore.getSteps(this)
        tvMacroSteps.text = if (steps.isEmpty()) {
            "No macro steps configured."
        } else {
            steps.mapIndexed { i, step -> step.describe(i) }.joinToString("\n")
        }

        val services = AccessibilityMonitor.getInstalledAccessibilityServices(this)
        tvServicesList.text = services.joinToString("\n\n") { svc ->
            "${svc.label}\n  pkg: ${svc.packageName}\n  status: ${svc.stateLabel}"
        }.ifEmpty { "No accessibility services found." }
    }
}
