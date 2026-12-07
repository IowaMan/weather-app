package com.example.weather.sync

import android.app.NotificationManager
import com.example.weather.data.AirQualityFeature
import com.example.weather.data.FeatureFreshness
import com.example.weather.data.GeoLocation
import com.example.weather.data.NwsHourlyPeriod
import com.example.weather.data.OpenMeteoSnapshot
import com.example.weather.data.PrecipitationFeature
import com.example.weather.data.PrecipitationPoint
import com.example.weather.data.UvFeature
import com.example.weather.data.WeatherDataSource
import com.example.weather.data.WeatherSnapshot
import com.example.weather.ui.theme.TempUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32])
class PrecipitationAlertsTest {

    private val now = Instant.parse("2026-12-07T16:00:00Z")

    @Before
    fun resetPrefs() {
        val app = RuntimeEnvironment.getApplication()
        PrecipitationAlertStore.setEnabled(app, false)
        PrecipitationAlertStore.clearCooldown(app)
    }

    @Test
    fun chanceAtOrBelow30PercentDoesNotAlert() {
        val periods = listOf(
            NwsHourlyPeriod(
                startTimeIso = now.toString(),
                endTimeIso = now.plusSeconds(3600).toString(),
                temperature = 58.0,
                temperatureUnit = "F",
                windSpeed = null,
                windDirection = null,
                shortForecast = "Slight Chance Rain",
                detailedForecast = null,
                precipitationProbability = 30.0
            )
        )
        val openMeteo = sampleOpenMeteo(listOf(0.5, 0.5))
        assertNull(
            PrecipitationAlertEvaluator.evaluate("Urbandale, IA", periods, openMeteo, now, TempUnit.FAHRENHEIT)
        )
    }

    @Test
    fun chanceAbove30ShowsPercentAndAmountInInchesOrMm() {
        val periods = listOf(
            NwsHourlyPeriod(
                startTimeIso = now.toString(),
                endTimeIso = now.plusSeconds(3600).toString(),
                temperature = 55.0,
                temperatureUnit = "F",
                windSpeed = null,
                windDirection = null,
                shortForecast = "Light Rain Likely",
                detailedForecast = null,
                precipitationProbability = 65.0
            )
        )
        val openMeteo = sampleOpenMeteo(listOf(0.8, 1.0, 0.7, 0.6)) // 3.1 mm ≈ 0.12 in

        val msgF = PrecipitationAlertEvaluator.evaluate("Urbandale, IA", periods, openMeteo, now, TempUnit.FAHRENHEIT)
        assertNotNull(msgF)
        assertEquals("Rain expected in Urbandale", msgF?.title)
        assertEquals("65% chance · ~0.12 in in the next hour", msgF?.body)

        val msgC = PrecipitationAlertEvaluator.evaluate("Urbandale, IA", periods, openMeteo, now, TempUnit.CELSIUS)
        assertNotNull(msgC)
        assertEquals("65% chance · ~3.1 mm in the next hour", msgC?.body)
    }

    @Test
    fun chanceAbove30WithoutAmountShowsPercentOnlyAndInfersSnow() {
        val periods = listOf(
            NwsHourlyPeriod(
                startTimeIso = now.toString(),
                endTimeIso = now.plusSeconds(3600).toString(),
                temperature = 28.0,
                temperatureUnit = "F",
                windSpeed = null,
                windDirection = null,
                shortForecast = "Snow Showers Likely",
                detailedForecast = null,
                precipitationProbability = 50.0
            )
        )
        val msg = PrecipitationAlertEvaluator.evaluate("Des Moines, IA", periods, null, now, TempUnit.FAHRENHEIT)
        assertNotNull(msg)
        assertEquals("Snow expected in Des Moines", msg?.title)
        assertEquals("50% chance in the next hour", msg?.body)
        assertNull(msg?.amountMm)
    }

    @Test
    fun periodsBeyondNextHourAreIgnored() {
        val periods = listOf(
            NwsHourlyPeriod(
                startTimeIso = now.plusSeconds(7200).toString(),
                endTimeIso = now.plusSeconds(10800).toString(),
                temperature = 55.0,
                temperatureUnit = "F",
                windSpeed = null,
                windDirection = null,
                shortForecast = "Thunderstorms",
                detailedForecast = null,
                precipitationProbability = 90.0
            )
        )
        assertNull(PrecipitationAlertEvaluator.evaluate("Des Moines, IA", periods, null, now, TempUnit.FAHRENHEIT))
    }

    @Test
    fun notifierPostsOnceRespectsCooldownAndResetsAfterDryCheck() {
        val app = RuntimeEnvironment.getApplication()
        val wetSnapshot = WeatherSnapshot(
            location = GeoLocation(41.6005, -93.6091, "Urbandale, IA"),
            periods = listOf(
                NwsHourlyPeriod(
                    startTimeIso = now.toString(),
                    endTimeIso = now.plusSeconds(3600).toString(),
                    temperature = 52.0,
                    temperatureUnit = "F",
                    windSpeed = null,
                    windDirection = null,
                    shortForecast = "Rain Showers",
                    detailedForecast = null,
                    precipitationProbability = 75.0
                )
            ),
            fetchedAtIso = now.toString(),
            source = WeatherDataSource.NETWORK,
            isStale = false
        )
        val drySnapshot = wetSnapshot.copy(
            periods = listOf(
                NwsHourlyPeriod(
                    startTimeIso = now.toString(),
                    endTimeIso = now.plusSeconds(3600).toString(),
                    temperature = 58.0,
                    temperatureUnit = "F",
                    windSpeed = null,
                    windDirection = null,
                    shortForecast = "Partly Cloudy",
                    detailedForecast = null,
                    precipitationProbability = 10.0
                )
            )
        )

        // Disabled by default
        assertFalse(PrecipitationNotifier.notifyIfNeeded(app, wetSnapshot, null, now))

        // Enable -> posts alert
        PrecipitationAlertStore.setEnabled(app, true)
        assertTrue(PrecipitationNotifier.notifyIfNeeded(app, wetSnapshot, sampleOpenMeteo(listOf(1.2, 1.3)), now))
        val nm = app.getSystemService(NotificationManager::class.java)
        assertEquals(1, shadowOf(nm).allNotifications.size)

        // Within 2h cooldown -> suppressed
        assertFalse(PrecipitationNotifier.notifyIfNeeded(app, wetSnapshot, null, now.plusSeconds(1800)))

        // Dry period clears cooldown -> later storm notifies immediately
        assertFalse(PrecipitationNotifier.notifyIfNeeded(app, drySnapshot, null, now.plusSeconds(3600)))
        val laterWet = wetSnapshot.copy(
            periods = listOf(
                wetSnapshot.periods.single().copy(
                    startTimeIso = now.plusSeconds(5400).toString(),
                    endTimeIso = now.plusSeconds(9000).toString()
                )
            )
        )
        assertTrue(PrecipitationNotifier.notifyIfNeeded(app, laterWet, null, now.plusSeconds(5400)))
    }

    private fun sampleOpenMeteo(amountsMm: List<Double>): OpenMeteoSnapshot = OpenMeteoSnapshot(
        airQuality = AirQualityFeature(null, FeatureFreshness.UNAVAILABLE, null, null),
        uv = UvFeature(null, null, FeatureFreshness.UNAVAILABLE, null, null),
        precipitation = PrecipitationFeature(
            points = amountsMm.mapIndexed { idx, mm -> PrecipitationPoint("16:${idx * 15}", mm) },
            freshness = FeatureFreshness.FRESH,
            fetchedAtIso = now.toString(),
            unit = "mm",
            message = null
        )
    )
}
