package com.example.weather.ui.theme

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import com.example.weather.R
import com.example.weather.data.NwsHourlyPeriod
import com.example.weather.data.PollutantReadings
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Unified weather visual state aligned with the Freedom! Weather Wear OS icon set and palette.
 */
@Immutable
enum class WeatherIconState(
    val label: String,
    val shortLabel: String,
    @param:DrawableRes val iconRes: Int,
    val tintArgb: Int
) {
    CLEAR_DAY("Clear", "Clear", R.drawable.ic_weather_clear_day, 0xFFFFD54F.toInt()),
    CLEAR_NIGHT("Clear", "Clear", R.drawable.ic_weather_clear_night, 0xFFB0BEC5.toInt()),
    PARTLY_CLOUDY("Partly Cloudy", "Ptly Cldy", R.drawable.ic_weather_partly_cloudy, 0xFFFFE082.toInt()),
    CLOUDY("Cloudy", "Cloudy", R.drawable.ic_weather_cloudy, 0xFFE0E0E0.toInt()),
    FOG("Fog", "Fog", R.drawable.ic_weather_fog, 0xFFE0E0E0.toInt()),
    DRIZZLE("Drizzle", "Drizzle", R.drawable.ic_weather_drizzle, 0xFF64B5F6.toInt()),
    RAIN("Rain", "Rain", R.drawable.ic_weather_rain, 0xFF64B5F6.toInt()),
    SNOW("Snow", "Snow", R.drawable.ic_weather_snow, 0xFFE1F5FE.toInt()),
    THUNDERSTORM("Storm", "Storm", R.drawable.ic_weather_thunderstorm, 0xFFFFB74D.toInt());

    val tintColor: Color get() = Color(tintArgb)
}

/** Pre-allocated ColorFilter map (zero per-frame allocation, matching Wear OS perf pattern). */
private val WeatherIconColorFiltersDark: Map<WeatherIconState, ColorFilter> =
    WeatherIconState.entries.associateWith { ColorFilter.tint(it.tintColor) }

private val WeatherIconColorFiltersLight: Map<WeatherIconState, ColorFilter> =
    WeatherIconState.entries.associateWith { state ->
        val lightTint = when (state) {
            WeatherIconState.CLEAR_DAY -> Color(0xFFE09F1F)
            WeatherIconState.CLEAR_NIGHT -> Color(0xFF5D6B80)
            WeatherIconState.PARTLY_CLOUDY -> Color(0xFFD98A1B)
            WeatherIconState.CLOUDY, WeatherIconState.FOG -> Color(0xFF6C7E96)
            WeatherIconState.DRIZZLE, WeatherIconState.RAIN -> Color(0xFF1E6FD9)
            WeatherIconState.SNOW -> Color(0xFF4A90D9)
            WeatherIconState.THUNDERSTORM -> Color(0xFFD97706)
        }
        ColorFilter.tint(lightTint)
    }

fun weatherIconColorFilter(state: WeatherIconState, isLightSurface: Boolean = false): ColorFilter =
    if (isLightSurface) WeatherIconColorFiltersLight.getValue(state)
    else WeatherIconColorFiltersDark.getValue(state)

fun weatherIconTintArgbForSurface(state: WeatherIconState, isLightSurface: Boolean = false): Int {
    if (!isLightSurface) return state.tintArgb
    return when (state) {
        WeatherIconState.CLEAR_DAY -> 0xFFE09F1F.toInt()
        WeatherIconState.CLEAR_NIGHT -> 0xFF5D6B80.toInt()
        WeatherIconState.PARTLY_CLOUDY -> 0xFFD98A1B.toInt()
        WeatherIconState.CLOUDY, WeatherIconState.FOG -> 0xFF6C7E96.toInt()
        WeatherIconState.DRIZZLE, WeatherIconState.RAIN -> 0xFF1E6FD9.toInt()
        WeatherIconState.SNOW -> 0xFF4A90D9.toInt()
        WeatherIconState.THUNDERSTORM -> 0xFFD97706.toInt()
    }
}

fun weatherIconStateForForecast(shortForecast: String?, isDaytime: Boolean = true): WeatherIconState {
    val t = shortForecast?.lowercase()?.trim().orEmpty()
    return when {
        "thunder" in t || "t-storm" in t || "storm" in t -> WeatherIconState.THUNDERSTORM
        "snow" in t || "blizzard" in t || "flurries" in t || "sleet" in t || "ice" in t || "freezing" in t -> WeatherIconState.SNOW
        "drizzle" in t || "sprinkle" in t -> WeatherIconState.DRIZZLE
        "rain" in t || "shower" in t -> WeatherIconState.RAIN
        "fog" in t || "mist" in t || "haze" in t || "smoke" in t -> WeatherIconState.FOG
        "partly" in t || "mostly sunny" in t || "mostly clear" in t || "few clouds" in t -> WeatherIconState.PARTLY_CLOUDY
        "cloud" in t || "overcast" in t -> WeatherIconState.CLOUDY
        "sunny" in t || "sun" in t -> WeatherIconState.CLEAR_DAY
        "clear" in t || "fair" in t -> if (isDaytime) WeatherIconState.CLEAR_DAY else WeatherIconState.CLEAR_NIGHT
        else -> if (isDaytime) WeatherIconState.PARTLY_CLOUDY else WeatherIconState.CLEAR_NIGHT
    }
}

fun isPeriodDaytime(period: NwsHourlyPeriod, zone: ZoneId): Boolean {
    val forecast = period.shortForecast?.lowercase().orEmpty()
    if ("sunny" in forecast) return true
    if ("night" in forecast) return false
    val hour = runCatching { Instant.parse(period.startTimeIso).atZone(zone).hour }.getOrNull() ?: return true
    return hour in 6..19
}

// ── Semantic AQI & UV helpers (exact Wear OS palette & thresholds) ──────────

fun aqiAccentArgb(usAqi: Int): Int = when {
    usAqi <= 50 -> 0xFF66BB6A.toInt()
    usAqi <= 100 -> 0xFFFFCA28.toInt()
    usAqi <= 150 -> 0xFFFFA726.toInt()
    usAqi <= 200 -> 0xFFEF5350.toInt()
    usAqi <= 300 -> 0xFFAB47BC.toInt()
    else -> 0xFFCE93D8.toInt()
}

fun aqiAccentColor(usAqi: Int): Color = Color(aqiAccentArgb(usAqi))

fun aqiCategoryLabel(usAqi: Int): String = when {
    usAqi <= 50 -> "Good"
    usAqi <= 100 -> "Moderate"
    usAqi <= 150 -> "Sensitive"
    usAqi <= 200 -> "Unhealthy"
    usAqi <= 300 -> "Very Unhealthy"
    else -> "Hazardous"
}

fun aqiAdvisoryText(usAqi: Int): String = when {
    usAqi <= 50 -> "Air quality is clean with little or no risk."
    usAqi <= 100 -> "Acceptable; sensitive groups should limit prolonged outdoor exertion."
    usAqi <= 150 -> "Sensitive groups may experience health effects."
    usAqi <= 200 -> "Everyone may begin to experience health effects."
    usAqi <= 300 -> "Health alert: everyone may experience more serious effects."
    else -> "Health warning of emergency conditions."
}

fun uvAccentColor(uvIndex: Double): Color = when {
    uvIndex < 3.0 -> Color(0xFF66BB6A)
    uvIndex < 6.0 -> Color(0xFFFFCA28)
    uvIndex < 8.0 -> Color(0xFFFFA726)
    uvIndex < 11.0 -> Color(0xFFEF5350)
    else -> Color(0xFFAB47BC)
}

fun uvCategoryLabel(uvIndex: Double): String = when {
    uvIndex < 3.0 -> "Low"
    uvIndex < 6.0 -> "Moderate"
    uvIndex < 8.0 -> "High"
    uvIndex < 11.0 -> "Very High"
    else -> "Extreme"
}

@Immutable
data class PollutantBreakdownItem(
    val code: String,
    val displayName: String,
    val sourceHint: String,
    val subAqi: Int?,
    val concentration: Double?,
    val unit: String
) {
    val categoryLabel: String? get() = subAqi?.let(::aqiCategoryLabel)
    val isElevated: Boolean get() = (subAqi ?: 0) > 50
}

fun PollutantReadings.rankedPollutants(): List<PollutantBreakdownItem> = listOf(
    PollutantBreakdownItem(
        code = "PM2.5",
        displayName = "PM2.5",
        sourceHint = "Smoke & fine particles",
        subAqi = usAqiPm25?.roundToInt(),
        concentration = pm25,
        unit = units["pm2_5"] ?: "µg/m³"
    ),
    PollutantBreakdownItem(
        code = "O₃",
        displayName = "Ozone (O₃)",
        sourceHint = "Ground-level smog",
        subAqi = usAqiOzone?.roundToInt(),
        concentration = ozone,
        unit = units["ozone"] ?: "µg/m³"
    ),
    PollutantBreakdownItem(
        code = "PM10",
        displayName = "PM10",
        sourceHint = "Dust & coarse particles",
        subAqi = usAqiPm10?.roundToInt(),
        concentration = pm10,
        unit = units["pm10"] ?: "µg/m³"
    ),
    PollutantBreakdownItem(
        code = "NO₂",
        displayName = "NO₂",
        sourceHint = "Traffic emissions",
        subAqi = usAqiNitrogenDioxide?.roundToInt(),
        concentration = nitrogenDioxide,
        unit = units["nitrogen_dioxide"] ?: "µg/m³"
    ),
    PollutantBreakdownItem(
        code = "SO₂",
        displayName = "SO₂",
        sourceHint = "Industrial emissions",
        subAqi = usAqiSulphurDioxide?.roundToInt(),
        concentration = sulphurDioxide,
        unit = units["sulphur_dioxide"] ?: "µg/m³"
    ),
    PollutantBreakdownItem(
        code = "CO",
        displayName = "CO",
        sourceHint = "Exhaust & combustion",
        subAqi = usAqiCarbonMonoxide?.roundToInt(),
        concentration = carbonMonoxide,
        unit = units["carbon_monoxide"] ?: "µg/m³"
    )
)
    .filter { it.subAqi != null || it.concentration != null }
    .sortedWith(
        compareByDescending<PollutantBreakdownItem> { it.subAqi != null }
            .thenByDescending { it.subAqi ?: 0 }
    )

fun List<PollutantBreakdownItem>.primaryDriver(): PollutantBreakdownItem? =
    firstOrNull { (it.subAqi ?: 0) > 0 } ?: firstOrNull { it.subAqi != null }

fun List<PollutantBreakdownItem>.focusedPollutants(minCount: Int = 3): List<PollutantBreakdownItem> {
    val elevated = filter { it.isElevated }
    return if (elevated.size >= minCount) elevated else take(minCount)
}
