package com.example.weather.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.view.View
import android.widget.TextView
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.weather.MainActivity
import com.example.weather.R
import com.example.weather.data.NwsWeatherRepository
import com.example.weather.data.PersistentWeatherCache
import com.example.weather.data.WeatherCacheRecord
import com.example.weather.ui.theme.WeatherIconState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WeatherWidgetProviderAndroidTest {
    @Before
    fun initializeWorkManager() {
        val app = RuntimeEnvironment.getApplication()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            app,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        File(app.filesDir, "weather_cache.json").delete()
        File(app.filesDir, "open_meteo_cache.json").delete()
        File(app.filesDir, "alerts_cache.json").delete()
    }

    @After
    fun tearDown() {
        WorkManagerTestInitHelper.closeWorkDatabase()
    }

    @Test
    fun initialNoCacheWidgetShowsUnavailableStateAndOpensThisApp() {
        val context = RuntimeEnvironment.getApplication()
        val manager = AppWidgetManager.getInstance(context)
        val widgetId = shadowOf(manager).createWidget(WeatherWidgetProvider::class.java, R.layout.weather_widget)

        WeatherWidgetProvider.render(context, manager, intArrayOf(widgetId))

        val widget = shadowOf(manager).getViewFor(widgetId)
        assertNotNull(widget)
        assertEquals("Des Moines, IA", widget.findViewById<TextView>(R.id.widget_location).text.toString())
        assertEquals("—", widget.findViewById<TextView>(R.id.widget_temperature).text.toString())
        assertEquals("Weather unavailable", widget.findViewById<TextView>(R.id.widget_condition).text.toString())
        assertEquals("No cached weather available", widget.findViewById<TextView>(R.id.widget_updated).text.toString())
        assertEquals(View.GONE, widget.findViewById<View>(R.id.widget_daily_container).visibility)

        widget.findViewById<View>(R.id.widget_root).performClick()
        val started = shadowOf(context).nextStartedActivity
        assertEquals(ComponentName(context, MainActivity::class.java), started.component)
        assertEquals(context.packageName, started.component?.packageName)
    }

    @Test
    fun cachedMultiDayForecastPopulatesTwoColumnFourDayRowsAndSummary() {
        val context = RuntimeEnvironment.getApplication()
        val zone = ZoneId.of("America/Chicago")
        val now = Instant.now().truncatedTo(ChronoUnit.HOURS)
        val location = NwsWeatherRepository.DEFAULT_LOCATION

        val day0Noon = now.atZone(zone).withHour(13).toInstant()
        val day0Night = now.atZone(zone).withHour(22).toInstant()
        val day1Noon = day0Noon.plus(1, ChronoUnit.DAYS)
        val day1Night = day0Night.plus(1, ChronoUnit.DAYS)
        val day2Noon = day0Noon.plus(2, ChronoUnit.DAYS)
        val day2Night = day0Night.plus(2, ChronoUnit.DAYS)
        val day3Noon = day0Noon.plus(3, ChronoUnit.DAYS)
        val day3Night = day0Night.plus(3, ChronoUnit.DAYS)

        val forecastJson = """
            {"properties":{"periods":[
              {"startTime":"${now}","endTime":"${now.plusSeconds(3600)}","temperature":35,"temperatureUnit":"F","shortForecast":"Clear"},
              {"startTime":"${day0Noon}","endTime":"${day0Noon.plusSeconds(3600)}","temperature":45,"temperatureUnit":"F","shortForecast":"Sunny"},
              {"startTime":"${day0Night}","endTime":"${day0Night.plusSeconds(3600)}","temperature":28,"temperatureUnit":"F","shortForecast":"Clear"},
              {"startTime":"${day1Noon}","endTime":"${day1Noon.plusSeconds(3600)}","temperature":48,"temperatureUnit":"F","shortForecast":"Sunny"},
              {"startTime":"${day1Night}","endTime":"${day1Night.plusSeconds(3600)}","temperature":28,"temperatureUnit":"F","shortForecast":"Partly Cloudy"},
              {"startTime":"${day2Noon}","endTime":"${day2Noon.plusSeconds(3600)}","temperature":47,"temperatureUnit":"F","shortForecast":"Partly Cloudy"},
              {"startTime":"${day2Night}","endTime":"${day2Night.plusSeconds(3600)}","temperature":27,"temperatureUnit":"F","shortForecast":"Clear"},
              {"startTime":"${day3Noon}","endTime":"${day3Noon.plusSeconds(3600)}","temperature":49,"temperatureUnit":"F","shortForecast":"Partly Cloudy"},
              {"startTime":"${day3Night}","endTime":"${day3Night.plusSeconds(3600)}","temperature":32,"temperatureUnit":"F","shortForecast":"Partly Cloudy"}
            ]}}
        """.trimIndent()
        PersistentWeatherCache(File(context.filesDir, "weather_cache.json")).write(
            WeatherCacheRecord(location, now.toString(), forecastJson, "America/Chicago")
        )

        val manager = AppWidgetManager.getInstance(context)
        val widgetId = shadowOf(manager).createWidget(WeatherWidgetProvider::class.java, R.layout.weather_widget)
        WeatherWidgetProvider.render(context, manager, intArrayOf(widgetId))

        val widget = shadowOf(manager).getViewFor(widgetId)
        assertEquals("35°", widget.findViewById<TextView>(R.id.widget_temperature).text.toString())
        assertTrue(widget.findViewById<TextView>(R.id.widget_condition).text.toString().contains("High of"))
        assertEquals(View.VISIBLE, widget.findViewById<View>(R.id.widget_daily_container).visibility)
        assertEquals("45°", widget.findViewById<TextView>(R.id.widget_day_high_0).text.toString())
        assertEquals("28°", widget.findViewById<TextView>(R.id.widget_day_low_0).text.toString())
        assertEquals("48°", widget.findViewById<TextView>(R.id.widget_day_high_1).text.toString())
        assertEquals("47°", widget.findViewById<TextView>(R.id.widget_day_high_2).text.toString())
        assertEquals("49°", widget.findViewById<TextView>(R.id.widget_day_high_3).text.toString())
        assertEquals("32°", widget.findViewById<TextView>(R.id.widget_day_low_3).text.toString())
        assertEquals(View.GONE, widget.findViewById<View>(R.id.widget_updated).visibility)
    }

    @Test
    fun sizeTiersAndWeatherGradientsResolveDistinctReadableBackgrounds() {
        assertEquals(WeatherWidgetProvider.WidgetSizeTier.COMPACT, WeatherWidgetProvider.selectSizeTier(160, 120))
        assertEquals(WeatherWidgetProvider.WidgetSizeTier.MEDIUM, WeatherWidgetProvider.selectSizeTier(280, 140))
        assertEquals(WeatherWidgetProvider.WidgetSizeTier.LARGE, WeatherWidgetProvider.selectSizeTier(280, 220))

        assertEquals(R.drawable.widget_bg_sky_sunny, WeatherWidgetProvider.resolveWeatherGradientRes(WeatherIconState.CLEAR_DAY, true, 13))
        assertEquals(R.drawable.widget_bg_sky_sunrise, WeatherWidgetProvider.resolveWeatherGradientRes(WeatherIconState.CLEAR_DAY, true, 6))
        assertEquals(R.drawable.widget_bg_sky_sunset, WeatherWidgetProvider.resolveWeatherGradientRes(WeatherIconState.CLEAR_DAY, true, 18))
        assertEquals(R.drawable.widget_bg_sky_night, WeatherWidgetProvider.resolveWeatherGradientRes(WeatherIconState.CLEAR_NIGHT, false, 22))
        assertEquals(R.drawable.widget_bg_sky_rain, WeatherWidgetProvider.resolveWeatherGradientRes(WeatherIconState.RAIN, true, 14))
        assertEquals(R.drawable.widget_bg_sky_storm, WeatherWidgetProvider.resolveWeatherGradientRes(WeatherIconState.THUNDERSTORM, true, 15))
        assertEquals(R.drawable.widget_bg_sky_snow, WeatherWidgetProvider.resolveWeatherGradientRes(WeatherIconState.SNOW, true, 11))
    }
}
