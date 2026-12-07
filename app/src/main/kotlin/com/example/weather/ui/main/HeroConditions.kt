package com.example.weather.ui.main

import com.example.weather.data.FeatureFreshness
import com.example.weather.data.GridMetric
import com.example.weather.data.GridMetricReading
import com.example.weather.data.NwsForecastDay
import com.example.weather.data.NwsHourlyPeriod
import com.example.weather.data.NwsStationObservation
import com.example.weather.data.ObservationSnapshot
import com.example.weather.sync.SyncPolicy
import com.example.weather.ui.theme.TempUnit
import com.example.weather.widget.WeatherWidgetProvider
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

private val COMPASS_DIRECTIONS = arrayOf(
    "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
    "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"
)

private val OBSERVED_TIME_FMT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("h:mm a", Locale.US)

private val WIND_NUMBER_REGEX = Regex("\\d+")

internal data class HeroDisplaySummary(
    val temperatureText: String,
    val feelsLikeText: String?,
    val conditionText: String,
    val highLowText: String?,
    val metadataLine: String?,
    val sourceCaption: String?
)

internal fun degreesToCompass(degrees: Double?): String? {
    val d = degrees?.takeIf { it.isFinite() } ?: return null
    val normalized = ((d % 360.0) + 360.0) % 360.0
    val index = (normalized / 22.5).roundToInt() % COMPASS_DIRECTIONS.size
    return COMPASS_DIRECTIONS[index]
}

internal fun parseWindSpeedMph(windSpeed: String?): Double? {
    if (windSpeed.isNullOrBlank()) return null
    val maxVal = WIND_NUMBER_REGEX.findAll(windSpeed)
        .mapNotNull { it.value.toDoubleOrNull() }
        .maxOrNull() ?: return null
    return if (windSpeed.contains("km/h", ignoreCase = true)) maxVal * 0.621371 else maxVal
}

/**
 * Resolves the active current temperature in Celsius:
 * prefers a fresh NWS station observation when available (matching the web app),
 * otherwise falls back to the current hourly NWS forecast period.
 */
internal fun resolveCurrentTempCelsius(
    observation: ObservationSnapshot?,
    current: NwsHourlyPeriod?
): Double? {
    val freshObs = observation?.observation?.takeIf { observation.freshness == FeatureFreshness.FRESH }
    if (freshObs?.temperatureC != null && freshObs.temperatureC.isFinite()) {
        return freshObs.temperatureC
    }
    val rawTemp = current?.temperature?.takeIf { it.isFinite() } ?: return null
    return toCelsius(rawTemp, current.temperatureUnit)
}

/**
 * Resolves the current "Feels like" temperature in Celsius:
 * 1. Fresh NWS station windChillC or heatIndexC when provided.
 * 2. NWS grid APPARENT_TEMPERATURE for the current forecast hour.
 * 3. Standard NOAA Wind Chill (<= 50°F, wind >= 3 mph) / Steadman Heat Index (>= 80°F, RH >= 40%)
 *    computed from current temperature, wind speed, and relative humidity.
 * 4. Air temperature itself in mild conditions so "Feels like" is always populated cleanly.
 */
internal fun resolveCurrentFeelsLikeCelsius(
    observation: ObservationSnapshot?,
    current: NwsHourlyPeriod?,
    gridReadings: List<GridMetricReading>
): Double? {
    val freshObs = observation?.observation?.takeIf { observation.freshness == FeatureFreshness.FRESH }

    freshObs?.windChillC?.takeIf { it.isFinite() }?.let { return it }
    freshObs?.heatIndexC?.takeIf { it.isFinite() }?.let { return it }

    val currentInstant = current?.startTimeIso?.let { runCatching { Instant.parse(it) }.getOrNull() }
    if (currentInstant != null) {
        val gridApparent = gridReadings.firstOrNull {
            it.metric == GridMetric.APPARENT_TEMPERATURE && it.hourStart == currentInstant
        }?.value?.takeIf { it.isFinite() }
        if (gridApparent != null) return gridApparent
    }

    val tempC = resolveCurrentTempCelsius(observation, current) ?: return null
    val windMph = freshObs?.windSpeedMps?.takeIf { it.isFinite() }?.let { it * 2.23694 }
        ?: parseWindSpeedMph(current?.windSpeed)
    val humidity = freshObs?.relativeHumidityPercent?.takeIf { it.isFinite() }

    return computeNoaaFeelsLikeCelsius(tempC, windMph, humidity)
}

internal fun computeNoaaFeelsLikeCelsius(
    tempC: Double,
    windMph: Double?,
    relativeHumidityPercent: Double?
): Double {
    val tempF = celsiusToFahrenheit(tempC)

    // Standard NWS Wind Chill formula (valid <= 50°F and wind >= 3 mph)
    if (tempF <= 50.0 && windMph != null && windMph >= 3.0) {
        val vPow = windMph.pow(0.16)
        val wcF = 35.74 + 0.6215 * tempF - 35.75 * vPow + 0.4275 * tempF * vPow
        return fahrenheitToCelsius(wcF)
    }

    // Standard NOAA Rothfusz Heat Index regression (valid >= 80°F and RH >= 40%)
    if (tempF >= 80.0 && relativeHumidityPercent != null && relativeHumidityPercent >= 40.0) {
        val rh = relativeHumidityPercent.coerceIn(0.0, 100.0)
        val t = tempF
        var hiF = -42.379 +
            2.04901523 * t +
            10.14333127 * rh -
            0.22475541 * t * rh -
            0.00683783 * t * t -
            0.05481717 * rh * rh +
            0.00122874 * t * t * rh +
            0.00085282 * t * rh * rh -
            0.00000199 * t * t * rh * rh
        if (rh < 13.0 && t in 80.0..112.0) {
            hiF -= ((13.0 - rh) / 4.0) * kotlin.math.sqrt((17.0 - kotlin.math.abs(t - 95.0)) / 17.0)
        } else if (rh > 85.0 && t in 80.0..87.0) {
            hiF += ((rh - 85.0) / 10.0) * ((87.0 - t) / 5.0)
        }
        return fahrenheitToCelsius(hiF)
    }

    return tempC
}

internal fun buildHeroSummary(
    state: ForecastUiState,
    current: NwsHourlyPeriod?,
    today: NwsForecastDay?,
    zone: ZoneId,
    tempUnit: TempUnit,
    syncSettings: SyncPolicy.SyncSettings,
    now: Instant = Instant.now()
): HeroDisplaySummary {
    val freshObs = state.observation?.observation?.takeIf { state.observation.freshness == FeatureFreshness.FRESH }
    val gridReadings = state.snapshot?.gridForecast?.readings.orEmpty()

    val currentTempC = resolveCurrentTempCelsius(state.observation, current)
    val temperatureText = currentTempC?.let { tempUnit.formatFromCelsius(it) }
        ?: if (state.isLoading || state.isRefreshing) "…" else "--°"

    val feelsLikeC = resolveCurrentFeelsLikeCelsius(state.observation, current, gridReadings)
    val feelsLikeText = feelsLikeC?.let { "Feels like ${tempUnit.formatShort(it, "C")}" }

    val baseCondition = current?.shortForecast ?: "Checking local weather"
    val currentPop = current?.precipitationProbability?.roundToInt() ?: 0
    val conditionText = if (current != null && currentPop >= 20 && !baseCondition.contains("%")) {
        "$baseCondition · $currentPop% chance"
    } else {
        baseCondition
    }

    val todayTemps = today?.periods?.mapNotNull { it.temperature }.orEmpty()
    val todayRawUnit = today?.periods?.firstNotNullOfOrNull { it.temperatureUnit } ?: "F"
    val highLowText = if (todayTemps.isNotEmpty()) {
        "H: ${tempUnit.formatShort(todayTemps.max(), todayRawUnit)}  ·  L: ${tempUnit.formatShort(todayTemps.min(), todayRawUnit)}"
    } else {
        null
    }

    val metaParts = buildList {
        formatHeroWind(freshObs, current, tempUnit)?.let { add(it) }
        freshObs?.relativeHumidityPercent?.takeIf { it.isFinite() }?.let { rh ->
            add("Humidity ${rh.roundToInt()}%")
        }
        state.openMeteo?.uv?.value?.takeIf { it.isFinite() && it >= 1.0 }?.let { uv ->
            val uvFormatted = if (uv % 1.0 == 0.0) uv.roundToInt().toString() else String.format(Locale.US, "%.1f", uv)
            add("UV $uvFormatted")
        }
    }
    val metadataLine = metaParts.takeIf { it.isNotEmpty() }?.joinToString("  ·  ")

    val syncSuffix = if (syncSettings.enabled) " · Every ${formatSyncIntervalCompact(syncSettings.intervalMinutes)}" else ""
    val sourceCaption = when {
        freshObs != null -> {
            val obsTime = runCatching {
                OBSERVED_TIME_FMT.withZone(zone).format(Instant.parse(freshObs.observedAtIso))
            }.getOrNull()
            val stationLabel = freshObs.stationName?.takeIf { it.isNotBlank() } ?: freshObs.stationId
            buildString {
                append(if (obsTime != null) "Observed $obsTime" else "Observed")
                if (stationLabel.isNotBlank()) append(" at $stationLabel")
                append(syncSuffix)
            }
        }
        state.snapshot != null -> {
            val age = WeatherWidgetProvider.formatUpdatedLabel(state.snapshot.fetchedAtIso, now)
            "$age$syncSuffix"
        }
        else -> null
    }

    return HeroDisplaySummary(
        temperatureText = temperatureText,
        feelsLikeText = feelsLikeText,
        conditionText = conditionText,
        highLowText = highLowText,
        metadataLine = metadataLine,
        sourceCaption = sourceCaption
    )
}

private fun formatHeroWind(
    obs: NwsStationObservation?,
    current: NwsHourlyPeriod?,
    tempUnit: TempUnit
): String? {
    val obsWindMps = obs?.windSpeedMps?.takeIf { it.isFinite() }
    if (obsWindMps != null) {
        val isF = tempUnit == TempUnit.FAHRENHEIT
        val speed = if (isF) (obsWindMps * 2.23694).roundToInt() else (obsWindMps * 3.6).roundToInt()
        val unit = if (isF) "mph" else "km/h"
        if (speed <= 0) return "Calm"
        val dir = degreesToCompass(obs.windDirectionDegrees)
        val gustSpeed = obs.windGustMps?.takeIf { it.isFinite() }?.let {
            if (isF) (it * 2.23694).roundToInt() else (it * 3.6).roundToInt()
        }
        val gustThreshold = if (isF) 7 else 11
        val gustPart = if (gustSpeed != null && gustSpeed >= speed + gustThreshold) " (gusts $gustSpeed)" else ""
        return "Wind ${if (dir != null) "$dir " else ""}$speed $unit$gustPart"
    }

    val periodWindMph = parseWindSpeedMph(current?.windSpeed)
    if (periodWindMph != null) {
        val isF = tempUnit == TempUnit.FAHRENHEIT
        val speed = if (isF) periodWindMph.roundToInt() else (periodWindMph * 1.60934).roundToInt()
        val unit = if (isF) "mph" else "km/h"
        if (speed <= 0) return "Calm"
        val dir = current?.windDirection?.takeIf { it.isNotBlank() }
        return "Wind ${if (dir != null) "$dir " else ""}$speed $unit"
    }
    return null
}

private fun formatSyncIntervalCompact(minutes: Int): String = when {
    minutes >= 60 && minutes % 60 == 0 -> "${minutes / 60}h"
    else -> "${minutes}m"
}

private fun toCelsius(value: Double, unit: String?): Double {
    val isCelsius = unit.equals("C", ignoreCase = true) || unit.equals("°C", ignoreCase = true)
    return if (isCelsius) value else fahrenheitToCelsius(value)
}

private fun celsiusToFahrenheit(c: Double): Double = (c * 9.0 / 5.0) + 32.0
private fun fahrenheitToCelsius(f: Double): Double = (f - 32.0) * 5.0 / 9.0
