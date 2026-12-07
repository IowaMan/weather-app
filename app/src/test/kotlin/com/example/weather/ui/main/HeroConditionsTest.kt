package com.example.weather.ui.main

import com.example.weather.data.AirQualityFeature
import com.example.weather.data.FeatureFreshness
import com.example.weather.data.ForecastGridSnapshot
import com.example.weather.data.GeoLocation
import com.example.weather.data.GridMetric
import com.example.weather.data.GridMetricReading
import com.example.weather.data.NwsForecastDay
import com.example.weather.data.NwsHourlyPeriod
import com.example.weather.data.NwsStationObservation
import com.example.weather.data.ObservationSnapshot
import com.example.weather.data.OpenMeteoSnapshot
import com.example.weather.data.PollutantReadings
import com.example.weather.data.PrecipitationFeature
import com.example.weather.data.UvFeature
import com.example.weather.data.WeatherDataSource
import com.example.weather.data.WeatherSnapshot
import com.example.weather.sync.SyncPolicy
import com.example.weather.ui.theme.TempUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class HeroConditionsTest {

    private val desMoines = GeoLocation(41.6005, -93.6091, "Des Moines, IA")
    private val hourStart = Instant.parse("2026-06-01T17:00:00Z")
    private val hourEnd = Instant.parse("2026-06-01T18:00:00Z")

    private fun samplePeriod(
        tempF: Double = 72.0,
        windSpeed: String? = "10 mph",
        windDirection: String? = "NW",
        shortForecast: String = "Partly Cloudy",
        pop: Double? = 10.0
    ) = NwsHourlyPeriod(
        startTimeIso = hourStart.toString(),
        endTimeIso = hourEnd.toString(),
        temperature = tempF,
        temperatureUnit = "F",
        windSpeed = windSpeed,
        windDirection = windDirection,
        shortForecast = shortForecast,
        detailedForecast = null,
        precipitationProbability = pop
    )

    private fun sampleObservation(
        freshness: FeatureFreshness = FeatureFreshness.FRESH,
        temperatureC: Double? = 22.2,
        humidity: Double? = 52.0,
        windMps: Double? = 4.0,
        gustMps: Double? = null,
        windDeg: Double? = 315.0,
        windChillC: Double? = null,
        heatIndexC: Double? = null
    ) = ObservationSnapshot(
        location = desMoines,
        observation = NwsStationObservation(
            stationId = "KDSM",
            stationName = "Des Moines Int'l",
            observedAtIso = hourStart.toString(),
            temperatureC = temperatureC,
            dewpointC = 12.0,
            relativeHumidityPercent = humidity,
            windSpeedMps = windMps,
            windGustMps = gustMps,
            windDirectionDegrees = windDeg,
            barometricPressurePa = 101500.0,
            visibilityMeters = 16093.0,
            precipitationLastHourMm = 0.0,
            heatIndexC = heatIndexC,
            windChillC = windChillC
        ),
        fetchedAtIso = hourStart.toString(),
        freshness = freshness,
        source = "KDSM",
        message = null
    )

    @Test
    fun prefersFreshStationWindChillOverGridAndFormula() {
        val obs = sampleObservation(temperatureC = -5.0, windChillC = -12.4)
        val grid = listOf(GridMetricReading(GridMetric.APPARENT_TEMPERATURE, -9.0, hourStart, hourEnd, hourStart))
        val result = resolveCurrentFeelsLikeCelsius(obs, samplePeriod(tempF = 24.0), grid)
        assertNotNull(result)
        assertEquals(-12.4, result!!, 0.01)
    }

    @Test
    fun prefersFreshStationHeatIndexOverGrid() {
        val obs = sampleObservation(temperatureC = 34.0, heatIndexC = 41.2)
        val grid = listOf(GridMetricReading(GridMetric.APPARENT_TEMPERATURE, 38.0, hourStart, hourEnd, hourStart))
        val result = resolveCurrentFeelsLikeCelsius(obs, samplePeriod(tempF = 93.0), grid)
        assertNotNull(result)
        assertEquals(41.2, result!!, 0.01)
    }

    @Test
    fun fallsBackToGridApparentTemperatureWhenStationHasNoWindChillOrHeatIndex() {
        val obs = sampleObservation(temperatureC = 22.2, windChillC = null, heatIndexC = null)
        val grid = listOf(GridMetricReading(GridMetric.APPARENT_TEMPERATURE, 20.5, hourStart, hourEnd, hourStart))
        val result = resolveCurrentFeelsLikeCelsius(obs, samplePeriod(tempF = 72.0), grid)
        assertNotNull(result)
        assertEquals(20.5, result!!, 0.01)
    }

    @Test
    fun computesNoaaWindChillWhenColdAndWindy() {
        // 20°F (-6.67°C) with 15 mph wind -> NWS wind chill ~6.2°F (-14.3°C)
        val tempC = (20.0 - 32.0) * 5.0 / 9.0
        val feelsC = computeNoaaFeelsLikeCelsius(tempC = tempC, windMph = 15.0, relativeHumidityPercent = 60.0)
        val feelsF = (feelsC * 9.0 / 5.0) + 32.0
        assertEquals(6.2, feelsF, 0.5)
    }

    @Test
    fun computesNoaaHeatIndexWhenHotAndHumid() {
        // 92°F (33.33°C) with 70% RH -> NOAA heat index ~112°F
        val tempC = (92.0 - 32.0) * 5.0 / 9.0
        val feelsC = computeNoaaFeelsLikeCelsius(tempC = tempC, windMph = 5.0, relativeHumidityPercent = 70.0)
        val feelsF = (feelsC * 9.0 / 5.0) + 32.0
        assertEquals(112.0, feelsF, 2.0)
    }

    @Test
    fun returnsAirTempInMildConditionsSoFeelsLikeIsAlwaysShown() {
        val tempC = 21.0
        val feelsC = computeNoaaFeelsLikeCelsius(tempC = tempC, windMph = 8.0, relativeHumidityPercent = 50.0)
        assertEquals(tempC, feelsC, 0.001)
    }

    @Test
    fun staleObservationFallsBackToCurrentForecastPeriod() {
        val staleObs = sampleObservation(freshness = FeatureFreshness.STALE, temperatureC = 5.0)
        val period = samplePeriod(tempF = 68.0)
        val tempC = resolveCurrentTempCelsius(staleObs, period)
        assertNotNull(tempC)
        assertEquals(20.0, tempC!!, 0.05)
    }

    @Test
    fun compassDirectionMapsAccurately() {
        assertEquals("N", degreesToCompass(0.0))
        assertEquals("E", degreesToCompass(90.0))
        assertEquals("S", degreesToCompass(180.0))
        assertEquals("W", degreesToCompass(270.0))
        assertEquals("NW", degreesToCompass(315.0))
        assertEquals("N", degreesToCompass(359.0))
    }

    @Test
    fun buildHeroSummaryIncludesFeelsLikeWindGustsHumidityUvAndStation() {
        val period = samplePeriod(tempF = 72.0, pop = 35.0)
        val today = NwsForecastDay(
            date = LocalDate.of(2026, 6, 1),
            periods = listOf(period, samplePeriod(tempF = 78.0), samplePeriod(tempF = 61.0))
        )
        val state = ForecastUiState(
            snapshot = WeatherSnapshot(
                location = desMoines,
                periods = today.periods,
                fetchedAtIso = hourStart.toString(),
                source = WeatherDataSource.NETWORK,
                isStale = false,
                timeZoneId = "America/Chicago",
                gridForecast = ForecastGridSnapshot(
                    listOf(GridMetricReading(GridMetric.APPARENT_TEMPERATURE, 20.6, hourStart, hourEnd, hourStart))
                )
            ),
            isLoading = false,
            isRefreshing = false,
            location = desMoines,
            observation = sampleObservation(
                temperatureC = 22.2, // 72°F
                humidity = 52.0,
                windMps = 4.5, // 10 mph
                gustMps = 9.0, // 20 mph (gust >= wind + 7)
                windDeg = 315.0 // NW
            ),
            openMeteo = OpenMeteoSnapshot(
                airQuality = AirQualityFeature(
                    readings = PollutantReadings(
                        usAqi = 37.0,
                        pm25 = 7.0,
                        pm10 = 11.0,
                        ozone = 42.0,
                        nitrogenDioxide = 10.0,
                        sulphurDioxide = 2.0,
                        carbonMonoxide = 180.0,
                        units = emptyMap(),
                        validTime = "2026-06-01T12:00",
                        timeZone = "America/Chicago"
                    ),
                    freshness = FeatureFreshness.FRESH,
                    fetchedAtIso = hourStart.toString(),
                    message = null
                ),
                uv = UvFeature(4.8, "2026-06-01T12:00", FeatureFreshness.FRESH, hourStart.toString(), null),
                precipitation = PrecipitationFeature(emptyList(), FeatureFreshness.FRESH, hourStart.toString(), "mm", null)
            )
        )

        val summary = buildHeroSummary(
            state = state,
            current = period,
            today = today,
            zone = ZoneId.of("America/Chicago"),
            tempUnit = TempUnit.FAHRENHEIT,
            syncSettings = SyncPolicy.SyncSettings(enabled = true, intervalMinutes = 60),
            now = hourStart
        )

        assertEquals("72°F", summary.temperatureText)
        assertEquals("Feels like 69°", summary.feelsLikeText)
        assertEquals("Partly Cloudy · 35% chance", summary.conditionText)
        assertEquals("H: 78°  ·  L: 61°", summary.highLowText)
        assertNotNull(summary.metadataLine)
        val meta = requireNotNull(summary.metadataLine)
        assertTrue(meta.contains("Wind NW 10 mph (gusts 20)"))
        assertTrue(meta.contains("Humidity 52%"))
        assertTrue(meta.contains("UV 4.8"))
        val caption = requireNotNull(summary.sourceCaption)
        assertTrue(caption.contains("Des Moines Int'l"))
        assertTrue(caption.contains("Every 1h"))
    }
}
