package com.watchdog.blockp

import android.content.Context

object KeywordFilterStore {
    private const val PREFS_NAME = "keyword_filter_prefs"
    private const val KEY_ENABLED = "filter_enabled"
    private const val KEY_BLOCKLIST = "blocklist_raw"
    private const val KEY_WHITELIST = "whitelist_raw"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }

    fun getBlocklistRaw(context: Context): String =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_BLOCKLIST, "") ?: ""

    fun setBlocklistRaw(context: Context, raw: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_BLOCKLIST, raw)
            .apply()
    }

    fun getWhitelistRaw(context: Context): String =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_WHITELIST, "") ?: ""

    fun setWhitelistRaw(context: Context, raw: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_WHITELIST, raw)
            .apply()
    }

    fun parseKeywords(raw: String): List<String> {
        return raw.split("\n", ",")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
    }

    fun getBlocklist(context: Context): List<String> = parseKeywords(getBlocklistRaw(context))

    fun getWhitelist(context: Context): List<String> = parseKeywords(getWhitelistRaw(context))
}
