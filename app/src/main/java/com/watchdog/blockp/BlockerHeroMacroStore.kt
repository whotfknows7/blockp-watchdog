package com.watchdog.blockp

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class MacroStepType {
    CLICK_TEXT,
    TAP_PERCENT,
    SCROLL_DOWN,
    SCROLL_UP,
    WAIT_MS
}

data class MacroStep(
    val type: MacroStepType,
    val textQuery: String = "",
    val xPercent: Float = 50f,
    val yPercent: Float = 50f,
    val delayMs: Long = 800L
) {
    fun describe(index: Int): String = when (type) {
        MacroStepType.CLICK_TEXT -> "${index + 1}. Click text: \"$textQuery\""
        MacroStepType.TAP_PERCENT -> "${index + 1}. Tap (${xPercent.toInt()}%, ${yPercent.toInt()}%)"
        MacroStepType.SCROLL_DOWN -> "${index + 1}. Scroll Down"
        MacroStepType.SCROLL_UP -> "${index + 1}. Scroll Up"
        MacroStepType.WAIT_MS -> "${index + 1}. Wait ${delayMs}ms"
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type.name)
        put("textQuery", textQuery)
        put("xPercent", xPercent.toDouble())
        put("yPercent", yPercent.toDouble())
        put("delayMs", delayMs)
    }

    companion object {
        fun fromJson(obj: JSONObject): MacroStep = MacroStep(
            type = MacroStepType.valueOf(obj.optString("type", MacroStepType.WAIT_MS.name)),
            textQuery = obj.optString("textQuery", ""),
            xPercent = obj.optDouble("xPercent", 50.0).toFloat(),
            yPercent = obj.optDouble("yPercent", 50.0).toFloat(),
            delayMs = obj.optLong("delayMs", 800L)
        )
    }
}

object BlockerHeroMacroStore {
    const val BLOCKER_HERO_PACKAGE = "com.blockerhero"
    private const val PREFS_NAME = "blocker_hero_prefs"
    private const val KEY_STEPS = "macro_steps_json"

    fun getSteps(context: Context): List<MacroStep> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_STEPS, null) ?: return defaultSteps()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { MacroStep.fromJson(arr.getJSONObject(it)) }
        } catch (_: Exception) {
            defaultSteps()
        }
    }

    fun saveSteps(context: Context, steps: List<MacroStep>) {
        val arr = JSONArray()
        steps.forEach { arr.put(it.toJson()) }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_STEPS, arr.toString())
            .apply()
    }

    fun addStep(context: Context, step: MacroStep) {
        val updated = getSteps(context).toMutableList().apply { add(step) }
        saveSteps(context, updated)
    }

    fun clearSteps(context: Context) {
        saveSteps(context, emptyList())
    }

    private fun defaultSteps(): List<MacroStep> = listOf(
        MacroStep(MacroStepType.WAIT_MS, delayMs = 1500L),
        MacroStep(MacroStepType.SCROLL_DOWN),
        MacroStep(MacroStepType.CLICK_TEXT, textQuery = "Anti-Uninstall"),
        MacroStep(MacroStepType.WAIT_MS, delayMs = 800L),
        MacroStep(MacroStepType.CLICK_TEXT, textQuery = "Reset"),
        MacroStep(MacroStepType.WAIT_MS, delayMs = 800L),
        MacroStep(MacroStepType.CLICK_TEXT, textQuery = "Confirm")
    )
}
