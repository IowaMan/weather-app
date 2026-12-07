package com.example.weather.data

import java.net.URI
import java.time.Duration
import java.time.Instant
import org.json.JSONObject

/** One supported grid metric valid over its original NWS interval. */
enum class GridMetric(val property: String, val label: String, val unit: String) {
    APPARENT_TEMPERATURE("apparentTemperature", "Feels like", "°C"),
    WIND_GUST("windGust", "Wind gust", "km/h"),
    SKY_COVER("skyCover", "Sky cover", "%"),
    SNOWFALL_AMOUNT("snowfallAmount", "Snowfall", "mm"),
    QUANTITATIVE_PRECIPITATION("quantitativePrecipitation", "Precipitation", "mm")
}

data class GridMetricReading(
    val metric: GridMetric,
    val value: Double?,
    val start: Instant,
    val end: Instant,
    val hourStart: Instant
) {
    val displayLabel: String get() = metric.label
    val displayUnit: String get() = metric.unit
}

data class ForecastGridSnapshot(val readings: List<GridMetricReading>)

object NwsGridParser {
    private val supportedUnits = mapOf(
        GridMetric.APPARENT_TEMPERATURE to "wmoUnit:degC",
        GridMetric.WIND_GUST to "wmoUnit:km_h-1",
        GridMetric.SKY_COVER to "wmoUnit:percent",
        GridMetric.SNOWFALL_AMOUNT to "wmoUnit:mm",
        GridMetric.QUANTITATIVE_PRECIPITATION to "wmoUnit:mm"
    )

    /** Parse the live /gridpoints response and associate each interval with overlapping forecast hours. */
    fun parse(json: String, periods: List<NwsHourlyPeriod>): ForecastGridSnapshot {
        val properties = JSONObject(json).optJSONObject("properties")
            ?: throw IllegalArgumentException("Missing grid properties")
        val results = mutableListOf<GridMetricReading>()
        for (metric in GridMetric.entries) {
            if (!properties.has(metric.property) || properties.isNull(metric.property)) continue
            val field = properties.optJSONObject(metric.property) ?: throw IllegalArgumentException("Invalid ${metric.property}")
            if (field.optString("uom") != supportedUnits.getValue(metric)) continue
            val values = field.optJSONArray("values") ?: throw IllegalArgumentException("Missing ${metric.property} values")
            for (i in 0 until values.length()) {
                val item = values.optJSONObject(i) ?: throw IllegalArgumentException("Invalid ${metric.property} value")
                val value = if (!item.has("value") || item.isNull("value")) null else {
                    val n = item.opt("value") as? Number ?: throw IllegalArgumentException("Non-numeric ${metric.property} value")
                    n.toDouble().takeIf { it.isFinite() } ?: throw IllegalArgumentException("Non-finite ${metric.property} value")
                }
                if (value == null) continue
                val validTime = item.optString("validTime").takeIf { it.isNotBlank() }
                    ?: throw IllegalArgumentException("Missing ${metric.property} validTime")
                val (start, end) = parseInterval(validTime)
                periods.forEach { period ->
                    val periodStart = Instant.parse(period.startTimeIso)
                    val periodEnd = period.endTimeIso?.let(Instant::parse) ?: periodStart.plus(Duration.ofHours(1))
                    if (start < periodEnd && periodStart < end) results += GridMetricReading(metric, value, start, end, periodStart)
                }
            }
        }
        return ForecastGridSnapshot(results)
    }

    private fun parseInterval(text: String): Pair<Instant, Instant> {
        val separator = text.indexOf('/')
        require(separator > 0 && separator < text.lastIndex) { "Invalid validTime interval" }
        val start = try { Instant.parse(text.substring(0, separator)) }
        catch (e: Exception) { throw IllegalArgumentException("Invalid validTime start", e) }
        val duration = try { Duration.parse(text.substring(separator + 1)) }
        catch (e: Exception) { throw IllegalArgumentException("Invalid validTime duration", e) }
        require(!duration.isNegative && !duration.isZero) { "Invalid validTime duration" }
        return start to start.plus(duration)
    }
}

object NwsGridEndpoints {
    fun parseForecastGrid(pointsJson: String): URI {
        val raw = JSONObject(pointsJson).optJSONObject("properties")?.optString("forecastGridData")
            ?.takeIf { !it.isNullOrBlank() } ?: throw IllegalArgumentException("Missing forecastGridData")
        val uri = URI(raw)
        require(uri.scheme == "https" && uri.host.equals("api.weather.gov", true) && uri.userInfo == null && uri.port in listOf(-1, 443) && uri.query == null && uri.fragment == null && Regex("^/gridpoints/[A-Z]{3}/\\d+,\\d+$").matches(uri.path)) { "Invalid NWS grid URL" }
        return uri
    }
}
