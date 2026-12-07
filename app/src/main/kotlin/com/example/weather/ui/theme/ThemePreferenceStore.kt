package com.example.weather.ui.theme

import android.content.Context

/** Persists explicit appearance choice; SYSTEM follows the device appearance. */
object ThemePreferenceStore {
    private const val PREFS = "weather_preferences"
    private const val MODE = "theme_mode"

    fun read(context: Context): ThemeMode = parseThemeMode(
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(MODE, null)
    )

    fun save(context: Context, mode: ThemeMode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(MODE, mode.name).apply()
    }
}

/** Pure decoder used for safe fallback if a future app version removes a mode. */
fun parseThemeMode(value: String?): ThemeMode = value?.let { raw ->
    ThemeMode.entries.firstOrNull { it.name == raw }
} ?: ThemeMode.SYSTEM
