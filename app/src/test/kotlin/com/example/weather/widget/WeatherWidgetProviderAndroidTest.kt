package com.example.weather.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.widget.TextView
import com.example.weather.MainActivity
import com.example.weather.R
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WeatherWidgetProviderAndroidTest {
    @Before
    fun initializeWorkManager() {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            RuntimeEnvironment.getApplication(),
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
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

        widget.findViewById<android.view.View>(R.id.widget_root).performClick()
        val started = shadowOf(context).nextStartedActivity
        assertEquals(ComponentName(context, MainActivity::class.java), started.component)
        assertEquals(context.packageName, started.component?.packageName)
    }
}
