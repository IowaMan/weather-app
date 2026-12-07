package com.example.weather.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import com.example.weather.MainActivity
import com.example.weather.R
import com.example.weather.data.NwsForecastDay
import com.example.weather.data.NwsHourlyPeriod
import com.example.weather.data.NwsWeatherParser
import com.example.weather.data.PersistentOpenMeteoCache
import com.example.weather.data.PersistentWeatherCache
import com.example.weather.data.PlaceIdentity
import com.example.weather.data.SelectedPlaceStore
import com.example.weather.data.WeatherDataSource
import com.example.weather.data.WeatherSnapshot
import com.example.weather.data.currentPeriod
import com.example.weather.data.groupForecastDays
import com.example.weather.sync.SyncScheduler
import com.example.weather.sync.SyncSettingsStore
import com.example.weather.ui.theme.TempUnit
import com.example.weather.ui.theme.ThemePreferenceStore
import com.example.weather.ui.theme.WeatherIconState
import com.example.weather.ui.theme.aqiAccentArgb
import com.example.weather.ui.theme.isPeriodDaytime
import com.example.weather.ui.theme.weatherIconStateForForecast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Serene, always-readable weather-gradient home screen widget with dual day/night
 * 4-day forecast icons and zero-polling WorkManager updates.
 */
class WeatherWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            SyncScheduler.triggerImmediateSync(context)
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        ioScope.launch {
            try {
                render(context, manager, ids)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        val pending = goAsync()
        ioScope.launch {
            try {
                render(context, manager, intArrayOf(appWidgetId))
            } finally {
                pending.finish()
            }
        }
    }

    override fun onEnabled(context: Context) {
        SyncScheduler.apply(context, SyncSettingsStore.read(context))
    }

    internal enum class WidgetSizeTier { COMPACT, MEDIUM, LARGE }

    internal data class DayForecastRowData(
        val dayShortLabel: String,
        @param:DrawableRes val dayIconRes: Int,
        @param:DrawableRes val nightIconRes: Int,
        val highText: String,
        val lowText: String
    )

    companion object {
        const val ACTION_REFRESH = "io.github.iowaman.freedomweather.widget.ACTION_REFRESH"

        private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val renderLock = Any()

        private val HOUR_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("ha", Locale.US)
        private val DAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.US)

        private val DAY_ROW_IDS = intArrayOf(
            R.id.widget_day_row_0, R.id.widget_day_row_1,
            R.id.widget_day_row_2, R.id.widget_day_row_3
        )
        private val DAY_DIV_IDS = intArrayOf(
            R.id.widget_day_div_0, R.id.widget_day_div_1, R.id.widget_day_div_2
        )
        private val DAY_NAME_IDS = intArrayOf(
            R.id.widget_day_name_0, R.id.widget_day_name_1,
            R.id.widget_day_name_2, R.id.widget_day_name_3
        )
        private val DAY_ICON_DAY_IDS = intArrayOf(
            R.id.widget_day_icon_day_0, R.id.widget_day_icon_day_1,
            R.id.widget_day_icon_day_2, R.id.widget_day_icon_day_3
        )
        private val DAY_ICON_NIGHT_IDS = intArrayOf(
            R.id.widget_day_icon_night_0, R.id.widget_day_icon_night_1,
            R.id.widget_day_icon_night_2, R.id.widget_day_icon_night_3
        )
        private val DAY_HIGH_IDS = intArrayOf(
            R.id.widget_day_high_0, R.id.widget_day_high_1,
            R.id.widget_day_high_2, R.id.widget_day_high_3
        )
        private val DAY_LOW_IDS = intArrayOf(
            R.id.widget_day_low_0, R.id.widget_day_low_1,
            R.id.widget_day_low_2, R.id.widget_day_low_3
        )

        private val HOUR_COL_IDS = intArrayOf(
            R.id.widget_hour_col_0, R.id.widget_hour_col_1,
            R.id.widget_hour_col_2, R.id.widget_hour_col_3
        )
        private val HOUR_TIME_IDS = intArrayOf(
            R.id.widget_hour_time_0, R.id.widget_hour_time_1,
            R.id.widget_hour_time_2, R.id.widget_hour_time_3
        )
        private val HOUR_ICON_IDS = intArrayOf(
            R.id.widget_hour_icon_0, R.id.widget_hour_icon_1,
            R.id.widget_hour_icon_2, R.id.widget_hour_icon_3
        )
        private val HOUR_TEMP_IDS = intArrayOf(
            R.id.widget_hour_temp_0, R.id.widget_hour_temp_1,
            R.id.widget_hour_temp_2, R.id.widget_hour_temp_3
        )

        fun refresh(context: Context) {
            ioScope.launch {
                refreshBlocking(context)
            }
        }

        fun refreshBlocking(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, WeatherWidgetProvider::class.java))
            render(context, manager, ids)
        }

        fun isPinSupported(context: Context): Boolean {
            return runCatching {
                AppWidgetManager.getInstance(context).isRequestPinAppWidgetSupported
            }.getOrDefault(false)
        }

        fun requestPin(context: Context): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            if (!manager.isRequestPinAppWidgetSupported) return false
            val provider = ComponentName(context, WeatherWidgetProvider::class.java)
            return manager.requestPinAppWidget(provider, null, null)
        }

        internal fun selectSizeTier(minWidthDp: Int, minHeightDp: Int): WidgetSizeTier = when {
            minWidthDp in 1..209 && minHeightDp in 1..179 -> WidgetSizeTier.COMPACT
            minHeightDp >= 205 -> WidgetSizeTier.LARGE
            else -> WidgetSizeTier.MEDIUM
        }

        /**
         * Maps weather state & local hour to an always-readable atmospheric gradient drawable.
         * Every gradient is calibrated so white & frosted-ice text maintains high contrast.
         */
        @DrawableRes
        internal fun resolveWeatherGradientRes(
            state: WeatherIconState,
            isDaytime: Boolean,
            localHour: Int
        ): Int = when (state) {
            WeatherIconState.THUNDERSTORM -> R.drawable.widget_bg_sky_storm
            WeatherIconState.RAIN, WeatherIconState.DRIZZLE -> R.drawable.widget_bg_sky_rain
            WeatherIconState.SNOW -> R.drawable.widget_bg_sky_snow
            WeatherIconState.FOG -> R.drawable.widget_bg_sky_fog
            WeatherIconState.CLOUDY -> if (isDaytime) R.drawable.widget_bg_sky_cloudy else R.drawable.widget_bg_sky_night
            WeatherIconState.PARTLY_CLOUDY -> when {
                !isDaytime -> R.drawable.widget_bg_sky_night
                localHour in 5..7 -> R.drawable.widget_bg_sky_sunrise
                localHour in 18..19 -> R.drawable.widget_bg_sky_sunset
                else -> R.drawable.widget_bg_sky_partly_cloudy
            }
            WeatherIconState.CLEAR_NIGHT -> R.drawable.widget_bg_sky_night
            WeatherIconState.CLEAR_DAY -> when {
                localHour in 5..7 -> R.drawable.widget_bg_sky_sunrise
                localHour in 18..19 -> R.drawable.widget_bg_sky_sunset
                !isDaytime -> R.drawable.widget_bg_sky_night
                else -> R.drawable.widget_bg_sky_sunny
            }
        }

        /** Multi-tone vector drawable for crisp layered sun/moon/cloud rendering on gradients. */
        @DrawableRes
        internal fun widgetIconRes(state: WeatherIconState, isDaytime: Boolean): Int = when (state) {
            WeatherIconState.CLEAR_DAY -> if (isDaytime) R.drawable.ic_w_sun else R.drawable.ic_w_moon
            WeatherIconState.CLEAR_NIGHT -> R.drawable.ic_w_moon
            WeatherIconState.PARTLY_CLOUDY ->
                if (isDaytime) R.drawable.ic_w_partly_cloudy_day else R.drawable.ic_w_partly_cloudy_night
            WeatherIconState.CLOUDY -> R.drawable.ic_w_cloudy
            WeatherIconState.FOG -> R.drawable.ic_w_fog
            WeatherIconState.DRIZZLE -> R.drawable.ic_w_drizzle
            WeatherIconState.RAIN -> R.drawable.ic_w_rain
            WeatherIconState.SNOW -> R.drawable.ic_w_snow
            WeatherIconState.THUNDERSTORM -> R.drawable.ic_w_storm
        }

        internal fun buildNaturalSummary(
            current: NwsHourlyPeriod?,
            days: List<NwsForecastDay>,
            zone: ZoneId,
            now: Instant,
            unit: TempUnit
        ): String {
            if (current == null) return "Weather unavailable"
            val localHour = now.atZone(zone).hour
            val isEveningOrNight = localHour >= 18 || localHour < 5
            val targetDay = if (isEveningOrNight && days.size >= 2) days[1] else days.firstOrNull()
            if (targetDay != null) {
                val temps = targetDay.periods.mapNotNull { it.temperature }
                val rawUnit = targetDay.periods.firstNotNullOfOrNull { it.temperatureUnit } ?: "F"
                val high = temps.maxOrNull()?.let { unit.formatShort(it, rawUnit) }
                val dayPeriod = pickDaytimePeriod(targetDay.periods, zone) ?: targetDay.periods.firstOrNull()
                val cond = conciseConditionWord(dayPeriod?.shortForecast)
                val whenWord = if (isEveningOrNight && days.size >= 2) "tomorrow" else "today"
                if (high != null && cond != null) {
                    return "$cond $whenWord. High of $high"
                }
            }
            return current.shortForecast ?: "Forecast ready"
        }

        internal fun buildFourDayRows(
            days: List<NwsForecastDay>,
            zone: ZoneId,
            unit: TempUnit
        ): List<DayForecastRowData> = days.take(4).map { day ->
            val temps = day.periods.mapNotNull { it.temperature }
            val rawUnit = day.periods.firstNotNullOfOrNull { it.temperatureUnit } ?: "F"
            val highText = temps.maxOrNull()?.let { unit.formatShort(it, rawUnit) } ?: "—"
            val lowText = temps.minOrNull()?.let { unit.formatShort(it, rawUnit) } ?: "—"

            val dayPeriod = pickDaytimePeriod(day.periods, zone) ?: day.periods.firstOrNull()
            val nightPeriod = pickNighttimePeriod(day.periods, zone) ?: day.periods.lastOrNull()

            val dayState = weatherIconStateForForecast(dayPeriod?.shortForecast, isDaytime = true)
            val nightState = weatherIconStateForForecast(nightPeriod?.shortForecast, isDaytime = false)

            DayForecastRowData(
                dayShortLabel = day.date.format(DAY_FMT),
                dayIconRes = widgetIconRes(dayState, isDaytime = true),
                nightIconRes = widgetIconRes(nightState, isDaytime = false),
                highText = highText,
                lowText = lowText
            )
        }

        private fun pickDaytimePeriod(periods: List<NwsHourlyPeriod>, zone: ZoneId): NwsHourlyPeriod? {
            val midday = periods.filter { p ->
                val h = runCatching { Instant.parse(p.startTimeIso).atZone(zone).hour }.getOrNull() ?: return@filter false
                h in 11..16
            }
            if (midday.isNotEmpty()) return midday[midday.size / 2]
            val daytime = periods.filter { p ->
                val h = runCatching { Instant.parse(p.startTimeIso).atZone(zone).hour }.getOrNull() ?: return@filter false
                h in 7..18
            }
            return daytime.getOrNull(daytime.size / 2)
        }

        private fun pickNighttimePeriod(periods: List<NwsHourlyPeriod>, zone: ZoneId): NwsHourlyPeriod? {
            val evening = periods.filter { p ->
                val h = runCatching { Instant.parse(p.startTimeIso).atZone(zone).hour }.getOrNull() ?: return@filter false
                h >= 20 || h <= 4
            }
            return evening.lastOrNull() ?: evening.firstOrNull()
        }

        private fun conciseConditionWord(raw: String?): String? {
            val t = raw?.lowercase()?.trim() ?: return null
            return when {
                "thunder" in t || "storm" in t -> "Storms"
                "snow" in t || "blizzard" in t || "sleet" in t -> "Snow"
                "rain" in t || "shower" in t -> "Rain"
                "drizzle" in t -> "Drizzle"
                "fog" in t || "mist" in t -> "Foggy"
                "partly" in t -> "Partly cloudy"
                "mostly sunny" in t -> "Mostly sunny"
                "mostly clear" in t -> "Mostly clear"
                "cloud" in t || "overcast" in t -> "Cloudy"
                "sunny" in t || "clear" in t || "fair" in t -> "Sunny"
                else -> raw.take(18)
            }
        }

        internal fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            if (ids.isEmpty()) return
            synchronized(renderLock) {
                val now = Instant.now()
                val selected = SelectedPlaceStore.selected(context)
                val tempUnit = ThemePreferenceStore.readTempUnit(context)

                val cacheRecord = PersistentWeatherCache(File(context.filesDir, "weather_cache.json")).read()
                val snapshot = cacheRecord?.takeIf { PlaceIdentity.matches(it.location, selected) }?.let {
                    try {
                        WeatherSnapshot(
                            location = it.location,
                            periods = NwsWeatherParser.parseHourly(it.hourlyForecastJson).periods,
                            fetchedAtIso = it.fetchedAtIso,
                            source = WeatherDataSource.CACHE,
                            isStale = true,
                            timeZoneId = it.timeZoneId
                        )
                    } catch (_: Exception) {
                        null
                    }
                }

                val openMeteo = PersistentOpenMeteoCache(File(context.filesDir, "open_meteo_cache.json")).read(selected)
                val usAqi = openMeteo?.airQuality?.readings?.usAqi?.roundToInt()

                val zone = snapshot?.timeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
                    ?: ZoneId.systemDefault()
                val localHour = now.atZone(zone).hour
                val periods = snapshot?.periods.orEmpty()
                val current = snapshot?.let { currentPeriod(periods, now) ?: periods.firstOrNull() }
                val isDaytime = current?.let { isPeriodDaytime(it, zone) } ?: (localHour in 6..19)
                val currentState = weatherIconStateForForecast(current?.shortForecast, isDaytime)

                val gradientBgRes = if (current != null) {
                    resolveWeatherGradientRes(currentState, isDaytime, localHour)
                } else {
                    R.drawable.widget_bg_sky_night
                }
                val heroIconRes = widgetIconRes(currentState, isDaytime)

                val days = groupForecastDays(periods, snapshot?.timeZoneId)
                val fourDays = buildFourDayRows(days, zone, tempUnit)
                val next4Hours = selectNextHours(periods, now, 4)

                val launchIntent = PendingIntent.getActivity(
                    context,
                    0,
                    Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val locationName = selected.name ?: "Des Moines, IA"
                val tempText = current?.temperature?.let { tempUnit.formatShort(it, current.temperatureUnit) } ?: "—"
                val summaryText = buildNaturalSummary(current, days, zone, now, tempUnit)
                val hasCache = snapshot != null && current != null
                val updatedText = if (hasCache) {
                    formatUpdatedLabel(snapshot.fetchedAtIso, now)
                } else {
                    "No cached weather available"
                }

                ids.forEach { widgetId ->
                    val options = runCatching { manager.getAppWidgetOptions(widgetId) }.getOrNull()
                    val minW = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
                    val minH = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
                    val tier = selectSizeTier(minW, minH)

                    val layoutRes = when (tier) {
                        WidgetSizeTier.COMPACT -> R.layout.weather_widget_compact
                        WidgetSizeTier.MEDIUM -> R.layout.weather_widget
                        WidgetSizeTier.LARGE -> R.layout.weather_widget_large
                    }

                    val views = RemoteViews(context.packageName, layoutRes)
                    views.setInt(R.id.widget_root, "setBackgroundResource", gradientBgRes)
                    views.setOnClickPendingIntent(R.id.widget_root, launchIntent)

                    views.setImageViewResource(R.id.widget_icon, heroIconRes)
                    views.setTextViewText(R.id.widget_temperature, tempText)
                    views.setTextViewText(R.id.widget_condition, summaryText)
                    views.setTextViewText(R.id.widget_location, locationName)

                    // Keep the widget serene like the reference when live data is loaded; show status when uncached
                    views.setTextViewText(R.id.widget_updated, updatedText)
                    views.setViewVisibility(R.id.widget_updated, if (hasCache) View.GONE else View.VISIBLE)

                    if (tier != WidgetSizeTier.COMPACT) {
                        bindFourDayList(views, fourDays)
                    }

                    if (tier == WidgetSizeTier.LARGE) {
                        bindHourlyStrip(views, next4Hours, zone, tempUnit, usAqi)
                    }

                    manager.updateAppWidget(widgetId, views)
                }
            }
        }

        private fun bindFourDayList(views: RemoteViews, rows: List<DayForecastRowData>) {
            if (rows.isEmpty()) {
                views.setViewVisibility(R.id.widget_daily_container, View.GONE)
                return
            }
            views.setViewVisibility(R.id.widget_daily_container, View.VISIBLE)

            for (i in 0 until 4) {
                val row = rows.getOrNull(i)
                if (row == null) {
                    views.setViewVisibility(DAY_ROW_IDS[i], View.GONE)
                    if (i > 0) views.setViewVisibility(DAY_DIV_IDS[i - 1], View.GONE)
                    continue
                }
                views.setViewVisibility(DAY_ROW_IDS[i], View.VISIBLE)
                if (i > 0) views.setViewVisibility(DAY_DIV_IDS[i - 1], View.VISIBLE)

                views.setTextViewText(DAY_NAME_IDS[i], row.dayShortLabel)
                views.setImageViewResource(DAY_ICON_DAY_IDS[i], row.dayIconRes)
                views.setImageViewResource(DAY_ICON_NIGHT_IDS[i], row.nightIconRes)
                views.setTextViewText(DAY_HIGH_IDS[i], row.highText)
                views.setTextViewText(DAY_LOW_IDS[i], row.lowText)
            }
        }

        private fun bindHourlyStrip(
            views: RemoteViews,
            hours: List<NwsHourlyPeriod>,
            zone: ZoneId,
            unit: TempUnit,
            usAqi: Int?
        ) {
            if (hours.isEmpty()) {
                views.setViewVisibility(R.id.widget_hourly_strip, View.GONE)
                return
            }
            views.setViewVisibility(R.id.widget_hourly_strip, View.VISIBLE)

            for (i in 0 until 4) {
                val period = hours.getOrNull(i)
                if (period == null) {
                    views.setViewVisibility(HOUR_COL_IDS[i], View.INVISIBLE)
                    continue
                }
                views.setViewVisibility(HOUR_COL_IDS[i], View.VISIBLE)

                val hourLabel = runCatching {
                    Instant.parse(period.startTimeIso).atZone(zone)
                        .format(HOUR_FMT).lowercase(Locale.US)
                        .replace("am", "a").replace("pm", "p")
                }.getOrDefault("—")
                val isDay = isPeriodDaytime(period, zone)
                val iconState = weatherIconStateForForecast(period.shortForecast, isDay)
                val temp = period.temperature?.let { unit.formatShort(it, period.temperatureUnit) } ?: "—"

                views.setTextViewText(HOUR_TIME_IDS[i], hourLabel)
                views.setImageViewResource(HOUR_ICON_IDS[i], widgetIconRes(iconState, isDay))
                views.setTextViewText(HOUR_TEMP_IDS[i], temp)
            }

            if (usAqi != null) {
                views.setViewVisibility(R.id.widget_aqi_badge, View.VISIBLE)
                views.setTextViewText(R.id.widget_aqi_badge, "AQI $usAqi")
                views.setTextColor(R.id.widget_aqi_badge, aqiAccentArgb(usAqi))
            } else {
                views.setViewVisibility(R.id.widget_aqi_badge, View.GONE)
            }
        }

        internal fun selectNextHours(periods: List<NwsHourlyPeriod>, now: Instant, count: Int): List<NwsHourlyPeriod> {
            if (periods.isEmpty()) return emptyList()
            val future = periods.filter { period ->
                val start = runCatching { Instant.parse(period.startTimeIso) }.getOrNull() ?: return@filter false
                start.isAfter(now)
            }
            if (future.size >= count) return future.take(count)
            val upcoming = periods.filter { period ->
                val end = period.endTimeIso?.let { runCatching { Instant.parse(it) }.getOrNull() }
                val start = runCatching { Instant.parse(period.startTimeIso) }.getOrNull()
                (end != null && end.isAfter(now)) || (start != null && !start.isBefore(now))
            }
            return (upcoming.ifEmpty { periods }).take(count)
        }

        internal fun formatUpdatedLabel(fetchedAtIso: String, now: Instant): String {
            val fetched = runCatching { Instant.parse(fetchedAtIso) }.getOrNull() ?: return "Updated recently"
            val ageMinutes = TimeUnit.MILLISECONDS.toMinutes(
                (now.toEpochMilli() - fetched.toEpochMilli()).coerceAtLeast(0L)
            )
            val ageText = when {
                ageMinutes < 1L -> "just now"
                ageMinutes < 60L -> "${ageMinutes}m ago"
                else -> "${ageMinutes / 60L}h ago"
            }
            return "Updated $ageText"
        }
    }
}
