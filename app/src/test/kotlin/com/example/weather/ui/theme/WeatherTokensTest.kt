package com.example.weather.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class WeatherTokensTest {
    @Test fun weatherPaletteMatchesReferenceTokens() {
        val sunny = weatherTokens(ThemeMode.WEATHER, false, SkyCondition.SUNNY)
        assertEquals(Color(0xFF1D60BD), sunny.bg)
        assertEquals(Color(0xFF2B74D4), sunny.card)
        assertEquals(Color(0xFFFFFFFF), sunny.ink)
        assertEquals(Color(0xFFFFD166), sunny.warm)
        assertEquals(Color(0xFF000000), weatherTokens(ThemeMode.OLED, false, SkyCondition.RAIN).bg)
    }

    @Test fun allSkyConditionsResolveDistinctAtmospheres() {
        val colors = SkyCondition.entries.map { weatherTokens(ThemeMode.WEATHER, false, it).bg }
        assertEquals(SkyCondition.entries.size, colors.distinct().size)
        assertNotEquals(weatherTokens(ThemeMode.LIGHT, false, SkyCondition.SUNNY).bg,
            weatherTokens(ThemeMode.DARK, false, SkyCondition.SUNNY).bg)
    }

    @Test fun forecastsMapToConditionsWithoutRequiringNumericData() {
        assertEquals(SkyCondition.STORM, skyConditionForForecast("Thunderstorms likely"))
        assertEquals(SkyCondition.SNOW, skyConditionForForecast("Light snow"))
        assertEquals(SkyCondition.RAIN, skyConditionForForecast("Chance rain showers"))
        assertEquals(SkyCondition.FOG, skyConditionForForecast("Patchy fog"))
        assertEquals(SkyCondition.SUNNY, skyConditionForForecast("Mostly Sunny"))
        assertEquals(SkyCondition.CLOUDY, skyConditionForForecast("Mostly cloudy"))
        assertEquals(SkyCondition.CLOUDY, skyConditionForForecast(null))
    }
}

class ThemePreferenceModeTest {
    @Test fun persistsEveryExplicitModeByStableEnumName() {
        ThemeMode.entries.forEach { mode -> assertEquals(mode, parseThemeMode(mode.name)) }
    }

    @Test fun missingOrUnknownPreferenceSafelyUsesSystemMode() {
        assertEquals(ThemeMode.SYSTEM, parseThemeMode(null))
        assertEquals(ThemeMode.SYSTEM, parseThemeMode("future-mode"))
    }
}
