package com.example.weather.data

import org.json.JSONObject
import java.time.Instant
import java.time.format.DateTimeParseException

data class NwsHourlyPeriod(
    val startTimeIso: String,
    val endTimeIso: String?,
    val temperature: Double?,
    val temperatureUnit: String?,
    val windSpeed: String?,
    val windDirection: String?,
    val shortForecast: String?,
    val detailedForecast: String?,
    val precipitationProbability: Double? = null,
    val precipitationProbabilityUnit: String? = null,
    val quantitativePrecipitation: Double? = null,
    val quantitativePrecipitationUnit: String? = null
)

data class NwsHourlyForecast(val periods: List<NwsHourlyPeriod>)

fun currentPeriod(periods: List<NwsHourlyPeriod>, now: Instant): NwsHourlyPeriod? = periods.firstOrNull { period ->
    try {
        val start = Instant.parse(period.startTimeIso)
        val end = period.endTimeIso?.let(Instant::parse) ?: return@firstOrNull false
        !now.isBefore(start) && now.isBefore(end)
    } catch (_: DateTimeParseException) { false }
}

object NwsWeatherParser {
    fun parseHourly(json: String): NwsHourlyForecast {
        val root = try { JSONObject(json) } catch (e: Exception) {
            throw IllegalArgumentException("Invalid JSON: ${e.message}", e)
        }
        val properties = root.optJSONObject("properties")
            ?: throw IllegalArgumentException("Missing or invalid 'properties' object")
        val periods = properties.optJSONArray("periods")
            ?: throw IllegalArgumentException("Missing or invalid 'periods' array")
        return NwsHourlyForecast((0 until periods.length()).map { index ->
            val item = periods.optJSONObject(index)
                ?: throw IllegalArgumentException("Period at index $index is not an object")
            NwsHourlyPeriod(
                startTimeIso = requiredString(item, "startTime"),
                endTimeIso = optionalString(item, "endTime"),
                temperature = optionalNumber(item, "temperature"),
                temperatureUnit = optionalString(item, "temperatureUnit"),
                windSpeed = optionalString(item, "windSpeed"),
                windDirection = optionalString(item, "windDirection"),
                shortForecast = optionalString(item, "shortForecast"),
                detailedForecast = optionalString(item, "detailedForecast"),
                precipitationProbability = quantity(item, "probabilityOfPrecipitation").first,
                precipitationProbabilityUnit = quantity(item, "probabilityOfPrecipitation").second,
                quantitativePrecipitation = quantity(item, "quantitativePrecipitation").first,
                quantitativePrecipitationUnit = quantity(item, "quantitativePrecipitation").second
            )
        })
    }

    private fun requiredString(obj: JSONObject, key: String): String {
        if (!obj.has(key) || obj.isNull(key)) throw IllegalArgumentException("Missing required field '$key'")
        return obj.get(key) as? String ?: throw IllegalArgumentException("Field '$key' must be a string")
    }

    private fun optionalString(obj: JSONObject, key: String): String? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return obj.get(key) as? String ?: throw IllegalArgumentException("Field '$key' must be a string or null")
    }

    private fun optionalNumber(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return (obj.get(key) as? Number)?.toDouble() ?: throw IllegalArgumentException("Field '$key' must be a number or null")
    }

    private fun quantity(obj: JSONObject, key: String): Pair<Double?, String?> {
        if (!obj.has(key) || obj.isNull(key)) return null to null
        val value = obj.get(key) as? JSONObject ?: throw IllegalArgumentException("Field '$key' must be an object or null")
        val amount = optionalNumber(value, "value")
        val unit = optionalString(value, "unitCode")
        return amount to unit
    }
}
