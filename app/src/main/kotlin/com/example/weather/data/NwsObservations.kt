package com.example.weather.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.abs

/**
 * Parses a single NWS observation from the /observations/latest endpoint.
 *
 * Rules:
 *  - All numeric fields are optional; null/missing/unit-missing => null (never zero).
 *  - Rejects malformed or non-finite readings.
 *  - Unit conversions are applied based on the NWS uom property.
 */
data class NwsStationObservation(
    val stationId: String,
    val stationName: String?,
    val observedAtIso: String,
    val temperatureC: Double?,
    val dewpointC: Double?,
    val relativeHumidityPercent: Double?,
    val windSpeedMps: Double?,
    val windGustMps: Double?,
    val windDirectionDegrees: Double?,
    val barometricPressurePa: Double?,
    val visibilityMeters: Double?,
    val precipitationLastHourMm: Double?,
    val heatIndexC: Double?,
    val windChillC: Double?
)

data class ObservationSnapshot(
    val location: GeoLocation, val observation: NwsStationObservation?, val fetchedAtIso: String?,
    val freshness: FeatureFreshness, val source: String?, val message: String?
)

object NwsObservationParser {

    private const val DEG_F_TO_C_OFFSET = 32.0
    private const val DEG_F_TO_C_SCALE = 5.0 / 9.0
    private const val KM_H_TO_MPS = 1.0 / 3.6
    private const val MPH_TO_MPS = 0.44704
    private const val KNOTS_TO_MPS = 0.514444
    private const val HPA_TO_PA = 100.0
    private const val KM_TO_M = 1000.0
    private const val MI_TO_M = 1609.344

    fun parseLatest(json: String, stationId: String): NwsStationObservation {
        val root = JSONObject(json)
        val props = root.optJSONObject("properties")
            ?: throw IllegalArgumentException("Missing 'properties' in observation response")

        val timestampIso = parseRequiredTimestamp(props)
        val stationName = props.optString("stationName", "").takeIf { it.isNotBlank() }

        val obs = props.optJSONObject("observationStations") // not used here, just for clarity
        // Parse individual fields
        val temperatureC = parseTemperature(props.optJSONObject("temperature"))
        val dewpointC = parseTemperature(props.optJSONObject("dewpoint"))
        val relativeHumidity = parsePercent(props.optJSONObject("relativeHumidity"))
        val windSpeed = parseWindSpeed(props.optJSONObject("windSpeed"))
        val windGust = parseWindSpeed(props.optJSONObject("windGust"))
        val windDirection = parseWindDirection(props.optJSONObject("windDirection"))
        val barometricPressure = parsePressure(props.optJSONObject("barometricPressure"))
        val visibility = parseVisibility(props.optJSONObject("visibility"))
        val precipitation = parsePrecipitation(props.optJSONObject("precipitationLastHour"))
        val heatIndex = parseTemperature(props.optJSONObject("heatIndex"))
        val windChill = parseTemperature(props.optJSONObject("windChill"))

        return NwsStationObservation(
            stationId = stationId,
            stationName = stationName,
            observedAtIso = timestampIso,
            temperatureC = temperatureC,
            dewpointC = dewpointC,
            relativeHumidityPercent = relativeHumidity,
            windSpeedMps = windSpeed,
            windGustMps = windGust,
            windDirectionDegrees = windDirection,
            barometricPressurePa = barometricPressure,
            visibilityMeters = visibility,
            precipitationLastHourMm = precipitation,
            heatIndexC = heatIndex,
            windChillC = windChill
        )
    }

    private fun parseRequiredTimestamp(props: JSONObject): String {
        val ts = props.optString("timestamp", "").takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Missing or blank timestamp")
        // Validate it's a valid ISO instant
        try {
            Instant.parse(ts)
        } catch (e: DateTimeParseException) {
            throw IllegalArgumentException("Invalid timestamp format: $ts", e)
        }
        return ts
    }

    private fun parseTemperature(obj: JSONObject?): Double? {
        val value = extractFiniteValue(obj) ?: return null
        val unit = extractUnit(obj)?.removePrefix("wmoUnit:") ?: return null
        return when (unit.lowercase(Locale.ROOT)) {
            "degc" -> value
            "degf" -> (value - DEG_F_TO_C_OFFSET) * DEG_F_TO_C_SCALE
            else -> null
        }
    }

    private fun parsePercent(obj: JSONObject?): Double? {
        val value = extractFiniteValue(obj) ?: return null
        val unit = extractUnit(obj)?.removePrefix("wmoUnit:") ?: return null
        return if (unit.lowercase(Locale.ROOT) == "percent") value else null
    }

    private fun parseWindSpeed(obj: JSONObject?): Double? {
        val value = extractFiniteValue(obj) ?: return null
        val unit = extractUnit(obj)?.removePrefix("wmoUnit:") ?: return null
        return when (unit.lowercase(Locale.ROOT)) {
            "m/s", "m_s-1" -> value
            "km/h", "km_h-1" -> value * KM_H_TO_MPS
            "mph", "mi_h-1" -> value * MPH_TO_MPS
            "kn", "knot", "knots" -> value * KNOTS_TO_MPS
            else -> null
        }
    }

    private fun parseWindDirection(obj: JSONObject?): Double? {
        val value = extractFiniteValue(obj) ?: return null
        val unit = extractUnit(obj)?.removePrefix("wmoUnit:") ?: return null
        return if (unit.lowercase(Locale.ROOT) in setOf("degrees", "degree_(angle)")) value else null
    }

    private fun parsePressure(obj: JSONObject?): Double? {
        val value = extractFiniteValue(obj) ?: return null
        val unit = extractUnit(obj)?.removePrefix("wmoUnit:") ?: return null
        return when (unit.lowercase(Locale.ROOT)) {
            "pa" -> value
            "hpa" -> value * HPA_TO_PA
            else -> null
        }
    }

    private fun parseVisibility(obj: JSONObject?): Double? {
        val value = extractFiniteValue(obj) ?: return null
        val unit = extractUnit(obj)?.removePrefix("wmoUnit:") ?: return null
        return when (unit.lowercase(Locale.ROOT)) {
            "m", "meters" -> value
            "km" -> value * KM_TO_M
            "mi" -> value * MI_TO_M
            else -> null
        }
    }

    private fun parsePrecipitation(obj: JSONObject?): Double? {
        val value = extractFiniteValue(obj) ?: return null
        val unit = extractUnit(obj)?.removePrefix("wmoUnit:") ?: return null
        return when (unit.lowercase(Locale.ROOT)) {
            "mm", "kg/m^2" -> value
            else -> null
        }
    }

    private fun extractFiniteValue(obj: JSONObject?): Double? {
        if (obj == null) return null
        val raw = obj.opt("value") ?: return null
        if (raw == JSONObject.NULL) return null
        val num = (raw as? Number)?.toDouble()
            ?: throw IllegalArgumentException("Observation value must be a JSON number")
        require(num.isFinite()) { "Observation value must be finite" }
        return num
    }

    private fun extractUnit(obj: JSONObject?): String? {
        val code = obj?.optString("unitCode", "")?.takeIf { it.isNotBlank() } ?: return null
        return code.removePrefix("wmoUnit:")
    }
}

/**
 * Repository for fetching current NWS station observations.
 *
 * - Uses NwsHttpTransport for HTTP.
 * - Validates station URLs strictly.
 * - Rejects future timestamps or stale data (> maxAge).
 * - Returns ObservationSnapshot with freshness and source.
 */
class NwsObservationRepository(
    private val transport: NwsHttpTransport = UrlConnectionNwsHttpTransport(),
    private val clock: Clock = Clock.systemUTC(),
    private val maxAge: Duration = Duration.ofHours(2)
) {

    suspend fun fetch(location: GeoLocation): ObservationSnapshot = withContext(Dispatchers.IO) {
        val fetchedAt = Instant.now(clock).toString()
        try {
            // Step 1: Get points endpoint to find observation stations
            val pointsUri = NwsWeatherEndpoints.pointsUri(location)
            val pointsResponse = transport.get(pointsUri)
            if (pointsResponse.statusCode != 200) {
                return@withContext ObservationSnapshot(
                    location = location,
                    observation = null,
                    fetchedAtIso = fetchedAt,
                    freshness = FeatureFreshness.UNAVAILABLE,
                    source = null,
                    message = "Points endpoint returned HTTP ${pointsResponse.statusCode}"
                )
            }

            val pointsJson = JSONObject(pointsResponse.body)
            val props = pointsJson.optJSONObject("properties")
                ?: return@withContext ObservationSnapshot(
                    location = location,
                    observation = null,
                    fetchedAtIso = fetchedAt,
                    freshness = FeatureFreshness.UNAVAILABLE,
                    source = null,
                    message = "Missing properties in points response"
                )

            val stationsUrl = props.opt("observationStations") as? String
                ?: return@withContext unavailable(location, fetchedAt, "NWS points response has no station-list URL")
            val stationListUri = try { URI(stationsUrl).also(NwsWeatherEndpoints::validateStationListUri) }
                catch (e: Exception) { return@withContext unavailable(location, fetchedAt, "Invalid NWS station-list URL") }
            val stationListResponse = transport.get(stationListUri)
            if (stationListResponse.statusCode != 200) return@withContext unavailable(location, fetchedAt, "Station list returned HTTP ${stationListResponse.statusCode}")
            val stationList = JSONObject(stationListResponse.body)
            val stationsArray = stationList.optJSONArray("observationStations")
                ?: return@withContext unavailable(location, fetchedAt, "NWS station list has no observationStations array")
            if (stationsArray.length() == 0) return@withContext unavailable(location, fetchedAt, "No nearby NWS stations")

            // NWS returns nearest-first. Validate the link before extracting an ID.
            val stationUrl = stationsArray.get(0) as? String
                ?: return@withContext unavailable(location, fetchedAt, "Invalid station entry")
            val stationUri = validateStationUrl(stationUrl)
                ?: return@withContext unavailable(location, fetchedAt, "Untrusted station URL")
            val stationId = stationUri.path.substringAfterLast('/')
            val latestUri = URI("https://api.weather.gov/stations/$stationId/observations/latest")
            NwsWeatherEndpoints.validateLatestObservationUri(latestUri)

            // Step 2: fetch only the nearest station's genuine latest observation
            val obsResponse = transport.get(latestUri)
            if (obsResponse.statusCode != 200) {
                return@withContext ObservationSnapshot(
                    location = location,
                    observation = null,
                    fetchedAtIso = fetchedAt,
                    freshness = FeatureFreshness.UNAVAILABLE,
                    source = "NWS station $stationId",
                    message = "Observation endpoint returned HTTP ${obsResponse.statusCode}"
                )
            }

            val observation = try {
                NwsObservationParser.parseLatest(obsResponse.body, stationId)
            } catch (e: Exception) {
                return@withContext ObservationSnapshot(
                    location = location,
                    observation = null,
                    fetchedAtIso = fetchedAt,
                    freshness = FeatureFreshness.UNAVAILABLE,
                    source = "NWS station $stationId",
                    message = "Failed to parse observation: ${e.message}"
                )
            }

            // Validate timestamp: reject future or stale
            val obsInstant = try {
                Instant.parse(observation.observedAtIso)
            } catch (e: DateTimeParseException) {
                return@withContext ObservationSnapshot(
                    location = location,
                    observation = null,
                    fetchedAtIso = fetchedAt,
                    freshness = FeatureFreshness.UNAVAILABLE,
                    source = "NWS station $stationId",
                    message = "Invalid observation timestamp"
                )
            }

            val now = Instant.now(clock)
            if (obsInstant.isAfter(now)) {
                return@withContext ObservationSnapshot(
                    location = location,
                    observation = null,
                    fetchedAtIso = fetchedAt,
                    freshness = FeatureFreshness.UNAVAILABLE,
                    source = "NWS station $stationId",
                    message = "Observation timestamp is in the future"
                )
            }

            val age = Duration.between(obsInstant, now)
            if (age.compareTo(maxAge) > 0) {
                return@withContext ObservationSnapshot(
                    location = location,
                    observation = null,
                    fetchedAtIso = fetchedAt,
                    freshness = FeatureFreshness.STALE,
                    source = "NWS station $stationId",
                    message = "Observation is older than ${maxAge.toHours()} hours"
                )
            }

            ObservationSnapshot(
                location = location,
                observation = observation,
                fetchedAtIso = fetchedAt,
                freshness = FeatureFreshness.FRESH,
                source = "NWS station $stationId",
                message = null
            )

        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ObservationSnapshot(
                location = location,
                observation = null,
                fetchedAtIso = fetchedAt,
                freshness = FeatureFreshness.UNAVAILABLE,
                source = null,
                message = "Unexpected error: ${e.message}"
            )
        }
    }

private fun unavailable(location: GeoLocation, fetchedAt: String, message: String) =
        ObservationSnapshot(location, null, fetchedAt, FeatureFreshness.UNAVAILABLE, null, message)

    /**
     * Validates that the station URL is HTTPS, points to api.weather.gov,
     * has no userinfo/port/query/fragment, and path matches /stations/{ID}.
     */
    private fun validateStationUrl(url: String): URI? = try {
        val uri = URI(url)
        val path = uri.rawPath ?: return null
        if (!uri.scheme.equals("https", true) || !"api.weather.gov".equals(uri.host, true) ||
            (uri.port != -1 && uri.port != 443) || uri.userInfo != null || uri.query != null || uri.fragment != null ||
            path.contains("..") || URI(path).normalize().toString() != path ||
            !Regex("^/stations/[A-Z0-9_-]+$").matches(path)) null else uri
    } catch (_: Exception) { null }
}