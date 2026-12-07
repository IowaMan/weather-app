package com.example.weather.ui.theme

import android.content.Context
import kotlin.math.roundToInt

enum class TempUnit(val symbol: String, val label: String) {
    FAHRENHEIT("°F", "Fahrenheit (°F)"),
    CELSIUS("°C", "Celsius (°C)");

    fun convertToDisplay(value: Double, sourceUnit: String?): Double {
        val isSourceCelsius = sourceUnit.equals("C", ignoreCase = true) ||
            sourceUnit.equals("°C", ignoreCase = true)
        return when {
            this == FAHRENHEIT && isSourceCelsius -> (value * 9.0 / 5.0) + 32.0
            this == CELSIUS && !isSourceCelsius -> (value - 32.0) * 5.0 / 9.0
            else -> value
        }
    }

    fun formatShort(value: Double, sourceUnit: String? = "F"): String =
        "${convertToDisplay(value, sourceUnit).roundToInt()}°"

    fun formatWithUnit(value: Double, sourceUnit: String? = "F"): String =
        "${convertToDisplay(value, sourceUnit).roundToInt()}$symbol"

    fun formatFromCelsius(celsius: Double): String =
        formatWithUnit(celsius, "C")

    companion object {
        val DEFAULT = FAHRENHEIT
    }
}

/** Persists explicit appearance choice; SYSTEM follows the device appearance. */
object ThemePreferenceStore {
    private const val PREFS = "weather_preferences"
    private const val MODE = "theme_mode"
    private const val TEMP_UNIT = "temp_unit"

    fun read(context: Context): ThemeMode = parseThemeMode(
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(MODE, null)
    )

    fun save(context: Context, mode: ThemeMode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(MODE, mode.name).apply()
    }

    fun readTempUnit(context: Context): TempUnit = parseTempUnit(
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(TEMP_UNIT, null)
    )

    fun saveTempUnit(context: Context, unit: TempUnit) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(TEMP_UNIT, unit.name).apply()
    }
}

/** Pure decoder used for safe fallback if a future app version removes a mode. */
fun parseThemeMode(value: String?): ThemeMode = value?.let { raw ->
    ThemeMode.entries.firstOrNull { it.name == raw }
} ?: ThemeMode.SYSTEM

fun parseTempUnit(value: String?): TempUnit = value?.let { raw ->
    TempUnit.entries.firstOrNull { it.name == raw }
} ?: TempUnit.DEFAULT

