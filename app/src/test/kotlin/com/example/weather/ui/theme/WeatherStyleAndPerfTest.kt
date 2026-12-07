package com.example.weather.ui.theme

import com.example.weather.data.GeoLocation
import com.example.weather.data.OpenMeteoParser
import com.example.weather.data.PersistentOpenMeteoCache
import com.example.weather.data.PollutantReadings
import com.example.weather.sync.SyncPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WeatherStyleAndPerfTest {

    @Test
    fun forecastStringsMapToWearOsAlignedIcons() {
        assertEquals(WeatherIconState.THUNDERSTORM, weatherIconStateForForecast("Chance Thunderstorms", true))
        assertEquals(WeatherIconState.SNOW, weatherIconStateForForecast("Light Snow Showers", true))
        assertEquals(WeatherIconState.RAIN, weatherIconStateForForecast("Heavy Rain Likely", true))
        assertEquals(WeatherIconState.DRIZZLE, weatherIconStateForForecast("Patchy Drizzle", true))
        assertEquals(WeatherIconState.FOG, weatherIconStateForForecast("Areas of Fog", true))
        assertEquals(WeatherIconState.PARTLY_CLOUDY, weatherIconStateForForecast("Partly Cloudy", true))
        assertEquals(WeatherIconState.CLOUDY, weatherIconStateForForecast("Mostly Cloudy", true))
        assertEquals(WeatherIconState.CLEAR_DAY, weatherIconStateForForecast("Clear", isDaytime = true))
        assertEquals(WeatherIconState.CLEAR_NIGHT, weatherIconStateForForecast("Clear", isDaytime = false))
    }

    @Test
    fun pollutantRankingIdentifiesPrimaryDriverAndSubIndices() {
        val raw = """
            {
              "timezone": "America/Chicago",
              "current": {
                "time": "2026-06-01T12:00",
                "us_aqi": 68,
                "pm2_5": 14.5,
                "pm10": 18.0,
                "ozone": 92.0,
                "nitrogen_dioxide": 11.0,
                "us_aqi_pm2_5": 56,
                "us_aqi_pm10": 17,
                "us_aqi_ozone": 68,
                "us_aqi_nitrogen_dioxide": 10
              },
              "current_units": { "pm2_5": "µg/m³", "ozone": "µg/m³" }
            }
        """.trimIndent()
        val parsed = OpenMeteoParser.parseAirQuality(raw)
        val ranked = parsed.rankedPollutants()
        val driver = ranked.primaryDriver()

        assertNotNull(driver)
        assertEquals("O₃", driver?.code)
        assertEquals(68, driver?.subAqi)
        assertEquals("Moderate", driver?.categoryLabel)
        assertEquals("Ground-level smog", driver?.sourceHint)
        assertEquals(listOf("O₃", "PM2.5", "PM10"), ranked.focusedPollutants(3).map { it.code })
    }

    @Test
    fun tempUnitConvertsBetweenFahrenheitAndCelsius() {
        assertEquals("72°F", TempUnit.FAHRENHEIT.formatWithUnit(72.0, "F"))
        assertEquals("22°C", TempUnit.CELSIUS.formatWithUnit(72.0, "F"))
        assertEquals("68°F", TempUnit.FAHRENHEIT.formatFromCelsius(20.0))
        assertEquals("20°C", TempUnit.CELSIUS.formatFromCelsius(20.0))
    }

    @Test
    fun syncPolicyEnforcesBatteryGuardAndDozeFlexWindow() {
        val decision = SyncPolicy.decide(SyncPolicy.SyncSettings(enabled = true, intervalMinutes = 60, pauseOnLowBattery = true))
        assertTrue(decision.requiresBatteryNotLow)
        assertEquals(15L, decision.flexIntervalMinutes)

        val shortDecision = SyncPolicy.decide(SyncPolicy.SyncSettings(enabled = true, intervalMinutes = 15, pauseOnLowBattery = false))
        assertEquals(false, shortDecision.requiresBatteryNotLow)
        assertEquals(5L, shortDecision.flexIntervalMinutes)
    }

    @Test
    fun openMeteoCachePersistsAndIsolatesLocations() {
        val file = File.createTempFile("open_meteo_test_", ".json")
        try {
            val cache = PersistentOpenMeteoCache(file)
            val desMoines = GeoLocation(41.6005, -93.6091, "Des Moines, IA")
            val chicago = GeoLocation(41.8781, -87.6298, "Chicago, IL")
            cache.write(
                desMoines,
                "2026-06-01T12:00:00Z",
                """{"timezone":"America/Chicago","current":{"time":"2026-06-01T12:00","us_aqi":35,"pm2_5":6.5,"us_aqi_pm2_5":35,"uv_index":4.2}}"""
            )

            val loaded = cache.read(desMoines)
            assertNotNull(loaded)
            assertEquals(35.0, loaded?.airQuality?.readings?.usAqi!!, 0.0)
            assertEquals(35.0, loaded.airQuality.readings.usAqiPm25!!, 0.0)
            assertEquals(4.2, loaded.uv.value!!, 0.0)
            assertNull(cache.read(chicago))
        } finally {
            file.delete()
        }
    }
}
