package com.watchdog.blockp

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

class WatchdogAccessibilityService : AccessibilityService() {

    enum class Mode {
        NONE,
        BLOCKP_RECOVERY,
        BLOCKER_HERO_MACRO
    }

    enum class Step {
        IDLE,
        FIND_TARGET_ENTRY,
        TURN_OFF,
        CONFIRM_OFF,
        WAIT_BEFORE_ON,
        TURN_ON,
        CONFIRM_ON
    }

    companion object {
        @Volatile
        private var mode: Mode = Mode.NONE

        @Volatile
        private var step: Step = Step.IDLE

        @Volatile
        private var targetLabel: String = "BlockP"

        @Volatile
        private var targetPackage: String = AccessibilityMonitor.TARGET_PACKAGE

        @Volatile
        private var armedAtMs: Long = 0L

        @Volatile
        private var isTestMode: Boolean = false

        @Volatile
        private var macroSteps: List<MacroStep> = emptyList()

        @Volatile
        private var macroIndex: Int = 0

        @Volatile
        private var macroStarted: Boolean = false

        private const val ARM_TIMEOUT_MS = 30_000L

        fun isBusy(): Boolean = mode != Mode.NONE

        fun armRecovery(label: String, packageName: String, testMode: Boolean = false) {
            mode = Mode.BLOCKP_RECOVERY
            targetLabel = label
            targetPackage = packageName
            isTestMode = testMode
            armedAtMs = System.currentTimeMillis()
            step = Step.FIND_TARGET_ENTRY
        }

        fun armBlockerHeroMacro(steps: List<MacroStep>, testMode: Boolean = false) {
            mode = Mode.BLOCKER_HERO_MACRO
            macroSteps = steps
            macroIndex = 0
            macroStarted = false
            isTestMode = testMode
            armedAtMs = System.currentTimeMillis()
            step = Step.IDLE
        }

        fun cancelAll(context: Context) {
            mode = Mode.NONE
            step = Step.IDLE
            isTestMode = false
            macroSteps = emptyList()
            macroIndex = 0
            macroStarted = false
            RecoveryOverlayManager.hide(context)
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var lastActionMs = 0L
    private var lastKeywordScanMs = 0L
    private var lastKeywordBlockMs = 0L
    private var allowPollRunnable: Runnable? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 1. Handle active recovery or BlockerHero macro first
        if (mode != Mode.NONE) {
            if (System.currentTimeMillis() - armedAtMs > ARM_TIMEOUT_MS) {
                resetState()
                return
            }
            val pkg = event?.packageName?.toString() ?: return
            if (mode == Mode.BLOCKP_RECOVERY && pkg == "com.android.settings") {
                processCurrentWindow()
            } else if (mode == Mode.BLOCKER_HERO_MACRO &&
                pkg == BlockerHeroMacroStore.BLOCKER_HERO_PACKAGE &&
                !macroStarted
            ) {
                macroStarted = true
                handler.postDelayed({ runNextMacroStep() }, 600L)
            }
            return
        }

        // 2. Real-time keyword scan across ALL windows (including split-screen & floating windows)
        if (KeywordFilterStore.isEnabled(this)) {
            val now = System.currentTimeMillis()
            if (now - lastKeywordScanMs >= 200L) {
                lastKeywordScanMs = now
                scanAllWindowsForKeywords()
            }
        }
    }

    private fun scanAllWindowsForKeywords() {
        val blocklist = KeywordFilterStore.getBlocklist(this)
        if (blocklist.isEmpty()) return
        val whitelist = KeywordFilterStore.getWhitelist(this)

        val allWindows = windows ?: return
        val dm = resources.displayMetrics
        val screenWidth = dm.widthPixels
        val screenHeight = dm.heightPixels

        var detected = false
        val floatingOrSplitWindows = mutableListOf<AccessibilityWindowInfo>()

        for (win in allWindows) {
            if (win.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER) {
                floatingOrSplitWindows.add(win)
                continue
            }
            val root = win.root ?: continue
            val pkg = root.packageName?.toString().orEmpty()
            // Never block our own watchdog UI so the user can edit keywords
            if (pkg == packageName) continue

            val textBuilder = StringBuilder()
            collectWindowText(root, textBuilder)
            val content = textBuilder.toString().lowercase()
            if (content.isBlank()) continue

            val isWhitelisted = whitelist.any { content.contains(it) || pkg.lowercase().contains(it) }
            if (isWhitelisted) continue

            val matchedBlocked = blocklist.any { content.contains(it) }
            if (matchedBlocked) {
                detected = true
                val bounds = Rect()
                win.getBoundsInScreen(bounds)
                val isPartialOrFloating = win.isInPictureInPictureMode ||
                    bounds.width() < (screenWidth * 0.92f) ||
                    bounds.height() < (screenHeight * 0.85f)
                if (isPartialOrFloating) {
                    floatingOrSplitWindows.add(win)
                }
            }
        }

        if (detected) {
            val now = System.currentTimeMillis()
            if (now - lastKeywordBlockMs < 1500L) return
            lastKeywordBlockMs = now
            eliminateMultiWindowAndGoHome(floatingOrSplitWindows)
        }
    }

    private fun collectWindowText(node: AccessibilityNodeInfo, out: StringBuilder, depth: Int = 0) {
        if (depth > 25) return
        node.text?.let {
            if (it.isNotBlank()) out.append(it).append(' ')
        }
        node.contentDescription?.let {
            if (it.isNotBlank()) out.append(it).append(' ')
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectWindowText(child, out, depth + 1)
        }
    }

    private fun eliminateMultiWindowAndGoHome(suspectWindows: List<AccessibilityWindowInfo>) {
        RecoveryOverlayManager.show(this, "Blocked keyword detected — returning home…", isTestMode = false)

        // Attempt to close floating/freeform/PiP windows via their Close/Dismiss buttons first
        for (win in suspectWindows) {
            val root = win.root ?: continue
            val closeLabels = listOf("Close", "Exit", "Dismiss", "Remove")
            for (label in closeLabels) {
                val btn = root.findAccessibilityNodeInfosByText(label).firstOrNull()
                if (btn != null && clickClickableParent(btn)) break
            }
        }

        // Force Home screen via both Accessibility global action and Launcher intent
        performGlobalAction(GLOBAL_ACTION_HOME)
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        try {
            startActivity(homeIntent)
        } catch (_: Exception) {
        }

        // Second pass to collapse any lingering split-screen or floating window
        handler.postDelayed({
            val remainingMultiWindow = (windows ?: emptyList()).any { win ->
                if (win.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER) return@any true
                if (win.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                    val pkg = win.root?.packageName?.toString().orEmpty()
                    if (pkg != packageName && win.isInPictureInPictureMode) return@any true
                }
                false
            }
            if (remainingMultiWindow) {
                performGlobalAction(GLOBAL_ACTION_BACK)
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
            handler.postDelayed({
                if (!isBusy()) {
                    RecoveryOverlayManager.hide(applicationContext)
                }
            }, 600L)
        }, 450L)
    }

    private fun runNextMacroStep() {
        if (mode != Mode.BLOCKER_HERO_MACRO) return
        if (System.currentTimeMillis() - armedAtMs > ARM_TIMEOUT_MS) {
            resetState()
            return
        }
        if (macroIndex >= macroSteps.size) {
            finishCurrentFlow("BlockerHero macro complete!")
            return
        }

        val current = macroSteps[macroIndex++]
        if (isTestMode) {
            RecoveryOverlayManager.updateStatus(current.describe(macroIndex - 1))
        }

        when (current.type) {
            MacroStepType.WAIT_MS -> {
                handler.postDelayed({ runNextMacroStep() }, current.delayMs)
            }

            MacroStepType.CLICK_TEXT -> {
                val root = rootInActiveWindow
                val node = root?.findAccessibilityNodeInfosByText(current.textQuery)?.firstOrNull()
                if (node != null) {
                    clickClickableParent(node)
                }
                handler.postDelayed({ runNextMacroStep() }, 700L)
            }

            MacroStepType.TAP_PERCENT -> {
                val dm = resources.displayMetrics
                val x = (current.xPercent / 100f) * dm.widthPixels
                val y = (current.yPercent / 100f) * dm.heightPixels
                performTapGesture(x, y)
                handler.postDelayed({ runNextMacroStep() }, 700L)
            }

            MacroStepType.SCROLL_DOWN -> {
                val dm = resources.displayMetrics
                val x = dm.widthPixels * 0.5f
                performSwipeGesture(x, dm.heightPixels * 0.75f, x, dm.heightPixels * 0.25f)
                handler.postDelayed({ runNextMacroStep() }, 800L)
            }

            MacroStepType.SCROLL_UP -> {
                val dm = resources.displayMetrics
                val x = dm.widthPixels * 0.5f
                performSwipeGesture(x, dm.heightPixels * 0.25f, x, dm.heightPixels * 0.75f)
                handler.postDelayed({ runNextMacroStep() }, 800L)
            }
        }
    }

    private fun performTapGesture(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 60L))
            .build()
        dispatchGesture(gesture, null, null)
    }

    private fun performSwipeGesture(x1: Float, y1: Float, x2: Float, y2: Float) {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 350L))
            .build()
        dispatchGesture(gesture, null, null)
    }

    private fun processCurrentWindow() {
        if (step == Step.IDLE || step == Step.WAIT_BEFORE_ON) return
        if (System.currentTimeMillis() - armedAtMs > ARM_TIMEOUT_MS) {
            resetState()
            return
        }

        val now = System.currentTimeMillis()
        if (now - lastActionMs < 350L) return

        val root = rootInActiveWindow ?: return
        when (step) {
            Step.FIND_TARGET_ENTRY -> {
                RecoveryOverlayManager.updateStatus("Locating BlockP in Accessibility Settings…")
                val entry = root.findAccessibilityNodeInfosByText("BlockP").firstOrNull()
                    ?: root.findAccessibilityNodeInfosByText(targetLabel).firstOrNull()
                    ?: root.findAccessibilityNodeInfosByText("Blocking Sites").firstOrNull()
                if (entry != null && clickClickableParent(entry)) {
                    lastActionMs = now
                    step = Step.TURN_OFF
                }
            }

            Step.TURN_OFF -> {
                RecoveryOverlayManager.updateStatus("Resetting malfunctioning switch…")
                val switchNode = findToggleSwitch(root)
                if (switchNode != null && switchNode.isChecked) {
                    if (clickClickableParent(switchNode)) {
                        lastActionMs = now
                        step = Step.CONFIRM_OFF
                    }
                } else if (switchNode != null && !switchNode.isChecked) {
                    lastActionMs = now
                    scheduleTurnOnAfterDelay()
                }
            }

            Step.CONFIRM_OFF -> {
                val stopBtn = findDialogButton(root, listOf("Stop", "Turn off", "OK"))
                if (stopBtn != null && clickClickableParent(stopBtn)) {
                    lastActionMs = now
                    scheduleTurnOnAfterDelay()
                }
            }

            Step.TURN_ON -> {
                RecoveryOverlayManager.updateStatus("Re-enabling BlockP…")
                val switchNode = findToggleSwitch(root)
                if (switchNode != null && !switchNode.isChecked) {
                    if (clickClickableParent(switchNode)) {
                        lastActionMs = now
                        step = Step.CONFIRM_ON
                        startPollingAllowButton()
                    }
                } else if (switchNode != null && switchNode.isChecked) {
                    lastActionMs = now
                    finishCurrentFlow("BlockP recovery complete!")
                }
            }

            Step.CONFIRM_ON -> {
                RecoveryOverlayManager.updateStatus("Waiting for permission countdown…")
                tryClickAllowButton(root)
            }

            Step.WAIT_BEFORE_ON, Step.IDLE -> Unit
        }
    }

    private fun scheduleTurnOnAfterDelay() {
        step = Step.WAIT_BEFORE_ON
        handler.postDelayed({
            if (step == Step.WAIT_BEFORE_ON) {
                step = Step.TURN_ON
                processCurrentWindow()
            }
        }, 500L)
    }

    private fun startPollingAllowButton() {
        allowPollRunnable?.let { handler.removeCallbacks(it) }
        val runnable = object : Runnable {
            override fun run() {
                if (step != Step.CONFIRM_ON) return
                if (System.currentTimeMillis() - armedAtMs > ARM_TIMEOUT_MS) {
                    resetState()
                    return
                }
                val root = rootInActiveWindow
                if (root == null || !tryClickAllowButton(root)) {
                    handler.postDelayed(this, 500L)
                }
            }
        }
        allowPollRunnable = runnable
        handler.postDelayed(runnable, 500L)
    }

    private fun tryClickAllowButton(root: AccessibilityNodeInfo): Boolean {
        val allowBtn = findDialogButton(root, listOf("Allow"))
        if (allowBtn != null && allowBtn.isEnabled) {
            if (clickClickableParent(allowBtn)) {
                lastActionMs = System.currentTimeMillis()
                finishCurrentFlow("BlockP recovery complete!")
                return true
            }
        }
        return false
    }

    private fun finishCurrentFlow(testDoneMessage: String) {
        if (isTestMode) {
            mode = Mode.NONE
            step = Step.IDLE
            macroStarted = false
            allowPollRunnable?.let { handler.removeCallbacks(it) }
            allowPollRunnable = null
            RecoveryOverlayManager.updateStatus("$testDoneMessage Tap 'Cancel Test' to close.")
        } else {
            performGlobalAction(GLOBAL_ACTION_HOME)
            handler.postDelayed({ resetState() }, 450L)
        }
    }

    override fun onInterrupt() {
        resetState()
    }

    private fun resetState() {
        mode = Mode.NONE
        step = Step.IDLE
        isTestMode = false
        macroSteps = emptyList()
        macroIndex = 0
        macroStarted = false
        allowPollRunnable?.let { handler.removeCallbacks(it) }
        allowPollRunnable = null
        RecoveryOverlayManager.hide(applicationContext)
    }

    private fun findToggleSwitch(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val cls = node.className?.toString().orEmpty()
        if (node.isCheckable && (
                cls.contains("Switch") ||
                    cls.contains("CompoundButton") ||
                    cls.contains("CheckBox")
                )
        ) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val match = findToggleSwitch(child)
            if (match != null) return match
        }
        return null
    }

    private fun findDialogButton(root: AccessibilityNodeInfo, labels: List<String>): AccessibilityNodeInfo? {
        for (label in labels) {
            val matches = root.findAccessibilityNodeInfosByText(label)
            for (node in matches) {
                val cls = node.className?.toString().orEmpty()
                if (cls.contains("Button") && node.isEnabled) {
                    return node
                }
            }
        }
        return null
    }

    private fun clickClickableParent(node: AccessibilityNodeInfo?): Boolean {
        var cur = node
        while (cur != null) {
            if (cur.isClickable && cur.isEnabled) {
                return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            cur = cur.parent
        }
        return false
    }
}
