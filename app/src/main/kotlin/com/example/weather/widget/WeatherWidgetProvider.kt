package com.example.weather.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.weather.MainActivity
import com.example.weather.R
import com.example.weather.data.NwsWeatherRepository
import com.example.weather.data.PersistentWeatherCache
import com.example.weather.data.SelectedPlaceStore
import com.example.weather.data.PlaceIdentity
import com.example.weather.data.UrlConnectionNwsHttpTransport
import com.example.weather.data.NwsWeatherParser
import com.example.weather.data.WeatherSnapshot
import com.example.weather.data.NwsHourlyPeriod
import com.example.weather.data.currentPeriod
import com.example.weather.data.WeatherDataSource
import com.example.weather.sync.SyncSettingsStore
import com.example.weather.sync.SyncScheduler
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class WeatherWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        ioScope.launch {
            try { render(context, manager, ids) } finally { pending.finish() }
        }
    }
    override fun onEnabled(context: Context) {
        SyncScheduler.apply(context, SyncSettingsStore.read(context))
        refresh(context)
    }
    companion object {
        private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun refresh(context: Context) {
            ioScope.launch {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(ComponentName(context, WeatherWidgetProvider::class.java))
                render(context, manager, ids)
            }
        }

        internal fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            if (ids.isEmpty()) return
            val cacheRecord = PersistentWeatherCache(File(context.filesDir, "weather_cache.json")).read()
            val selected = SelectedPlaceStore.selected(context)
            val record = cacheRecord?.takeIf { PlaceIdentity.matches(it.location, selected) }?.let {
                try { WeatherSnapshot(it.location, NwsWeatherParser.parseHourly(it.hourlyForecastJson).periods, it.fetchedAtIso, WeatherDataSource.CACHE, true) } catch (_: Exception) { null }
            }
            val views = RemoteViews(context.packageName, R.layout.weather_widget)
            val launch = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.widget_root, launch)
            views.setTextViewText(R.id.widget_location, selected.name ?: "Des Moines, IA")
            val current = record?.let { currentPeriod(it.periods, Instant.now()) }
            views.setTextViewText(R.id.widget_temperature, current?.temperature?.let { "${it.toInt()}°${current.temperatureUnit.orEmpty()}" } ?: "—")
            views.setTextViewText(R.id.widget_condition, current?.shortForecast ?: "Weather unavailable")
            val updated = record?.let {
                val time = try { DateTimeFormatter.ofPattern("MMM d, h:mm a").withZone(ZoneId.systemDefault()).format(Instant.parse(it.fetchedAtIso)) } catch (_: Exception) { it.fetchedAtIso }
                "Updated $time${if (it.source == WeatherDataSource.CACHE) " · cached" else ""}"
            } ?: "No cached weather available"
            views.setTextViewText(R.id.widget_updated, updated)
            ids.forEach { manager.updateAppWidget(it, views) }
        }
    }
}
