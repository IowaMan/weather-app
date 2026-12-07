package com.example.weather.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.time.Clock
import java.time.Instant
import java.util.Locale
import kotlin.math.abs

// ---------------------------------------------------------------------------
// Open-Meteo Feature Support
// Air quality data provided by Open-Meteo, powered by CAMS (Copernicus
// Atmosphere Monitoring Service). Attribution: https://open-meteo.com
// and https://atmosphere.copernicus.eu
// ---------------------------------------------------------------------------

enum class FeatureFreshness { FRESH, STALE, UNAVAILABLE }

data class PollutantReadings(
    val usAqi: Double?,
    val pm25: Double?,
    val pm10: Double?,
    val ozone: Double?,
    val nitrogenDioxide: Double?,
    val sulphurDioxide: Double?,
    val carbonMonoxide: Double?,
    val units: Map<String, String>,
    val validTime: String?,
    val timeZone: String?,
    val usAqiPm25: Double? = null,
    val usAqiPm10: Double? = null,
    val usAqiOzone: Double? = null,
    val usAqiNitrogenDioxide: Double? = null,
    val usAqiSulphurDioxide: Double? = null,
    val usAqiCarbonMonoxide: Double? = null
)

data class PrecipitationPoint(val time: String, val amount: Double)
data class ParsedPrecipitation(val unit: String?, val points: List<PrecipitationPoint>, val timeZone: String?)

data class AirQualityFeature(
    val readings: PollutantReadings?,
    val freshness: FeatureFreshness,
    val fetchedAtIso: String?,
    val message: String?
)

data class UvFeature(
    val value: Double?,
    val validTime: String?,
    val freshness: FeatureFreshness,
    val fetchedAtIso: String?,
    val message: String?
)

data class PrecipitationFeature(
    val points: List<PrecipitationPoint>,
    val freshness: FeatureFreshness,
    val fetchedAtIso: String?,
    val unit: String?,
    val message: String?,
    val timeZone: String? = null
)

data class OpenMeteoSnapshot(
    val airQuality: AirQualityFeature,
    val uv: UvFeature,
    val precipitation: PrecipitationFeature
)

// ---------------------------------------------------------------------------
// Strict JSON Parsers
// ---------------------------------------------------------------------------

object OpenMeteoParser {

    private fun finiteOrNull(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val v = obj.opt(key)
        if (v is Number) {
            val d = v.toDouble()
            if (!d.isFinite()) throw IllegalArgumentException("Non-finite value for $key")
            return d
        }
        throw IllegalArgumentException("Invalid numeric value for $key")
    }

    fun parseAirQuality(json: String): PollutantReadings {
        val root = JSONObject(json)
        val current = root.optJSONObject("current")
            ?: throw IllegalArgumentException("Missing 'current' object")
        val currentUnits = root.optJSONObject("current_units") ?: JSONObject()

        val units = mutableMapOf<String, String>()
        for (key in listOf("us_aqi", "pm2_5", "pm10", "ozone", "nitrogen_dioxide", "sulphur_dioxide", "carbon_monoxide")) {
            if (currentUnits.has(key) && !currentUnits.isNull(key)) {
                units[key] = currentUnits.getString(key)
            }
        }

        val validTime = if (current.has("time") && !current.isNull("time")) current.getString("time") else null

        return PollutantReadings(
            usAqi = finiteOrNull(current, "us_aqi"),
            pm25 = finiteOrNull(current, "pm2_5"),
            pm10 = finiteOrNull(current, "pm10"),
            ozone = finiteOrNull(current, "ozone"),
            nitrogenDioxide = finiteOrNull(current, "nitrogen_dioxide"),
            sulphurDioxide = finiteOrNull(current, "sulphur_dioxide"),
            carbonMonoxide = finiteOrNull(current, "carbon_monoxide"),
            units = units,
            validTime = validTime,
            timeZone = root.optString("timezone").takeIf { it.isNotBlank() },
            usAqiPm25 = finiteOrNull(current, "us_aqi_pm2_5"),
            usAqiPm10 = finiteOrNull(current, "us_aqi_pm10"),
            usAqiOzone = finiteOrNull(current, "us_aqi_ozone"),
            usAqiNitrogenDioxide = finiteOrNull(current, "us_aqi_nitrogen_dioxide"),
            usAqiSulphurDioxide = finiteOrNull(current, "us_aqi_sulphur_dioxide"),
            usAqiCarbonMonoxide = finiteOrNull(current, "us_aqi_carbon_monoxide")
        )
    }

    fun parseUv(json: String): Pair<String?, Double?> {
        val root = JSONObject(json)
        val current = root.optJSONObject("current")
            ?: throw IllegalArgumentException("Missing 'current' object")

        val time = if (current.has("time") && !current.isNull("time")) current.getString("time") else null
        val uv = finiteOrNull(current, "uv_index")
        return Pair(time, uv)
    }

    fun parsePrecipitation(json: String): ParsedPrecipitation {
        val root = JSONObject(json)
        val minutely15 = root.optJSONObject("minutely_15")
            ?: throw IllegalArgumentException("Missing 'minutely_15' object")
        val units = root.optJSONObject("minutely_15_units")

        val timeArr = minutely15.optJSONArray("time")
        val precipArr = minutely15.optJSONArray("precipitation")

        if (timeArr == null || precipArr == null) {
            throw IllegalArgumentException("Missing minutely precipitation arrays")
        }

        val minSize = minOf(timeArr.length(), precipArr.length())
        val points = mutableListOf<PrecipitationPoint>()

        for (i in 0 until minSize) {
            val t = if (timeArr.isNull(i)) null else timeArr.optString(i, null)
            val p = if (precipArr.isNull(i)) null else {
                val raw = precipArr.opt(i)
                if (raw is Number) {
                    val d = raw.toDouble()
                    if (d.isFinite()) d else null
                } else null
            }
            if (t != null && p != null) {
                points.add(PrecipitationPoint(t, p))
            }
        }

        val unit = if (units != null && units.has("precipitation") && !units.isNull("precipitation")) {
            units.getString("precipitation")
        } else null
        if (points.isNotEmpty() && unit.isNullOrBlank()) {
            throw IllegalArgumentException("Missing precipitation unit")
        }

        return ParsedPrecipitation(unit, points, root.optString("timezone").takeIf { it.isNotBlank() })
    }
}

// ---------------------------------------------------------------------------
// URL Builders
// ---------------------------------------------------------------------------

object OpenMeteoUrls {

    fun buildAirQualityUrl(lat: Double, lon: Double): URI {
        requireValidCoords(lat, lon)
        val latStr = String.format(Locale.US, "%.4f", lat)
        val lonStr = String.format(Locale.US, "%.4f", lon)
        return URI("https://air-quality-api.open-meteo.com/v1/air-quality" +
                "?latitude=$latStr&longitude=$lonStr" +
                "&current=us_aqi,pm2_5,pm10,ozone,nitrogen_dioxide,sulphur_dioxide,carbon_monoxide,uv_index," +
                "us_aqi_pm2_5,us_aqi_pm10,us_aqi_ozone,us_aqi_nitrogen_dioxide,us_aqi_sulphur_dioxide,us_aqi_carbon_monoxide" +
                "&timezone=auto")
    }

    fun buildPrecipitationUrl(lat: Double, lon: Double): URI {
        requireValidCoords(lat, lon)
        val latStr = String.format(Locale.US, "%.4f", lat)
        val lonStr = String.format(Locale.US, "%.4f", lon)
        return URI("https://api.open-meteo.com/v1/forecast" +
                "?latitude=$latStr&longitude=$lonStr" +
                "&minutely_15=precipitation&forecast_minutely_15=4&precipitation_unit=mm" +
                "&timezone=auto")
    }

    private fun requireValidCoords(lat: Double, lon: Double) {
        require(lat.isFinite() && lat in -90.0..90.0) { "Latitude must be finite and in [-90, 90]" }
        require(lon.isFinite() && lon in -180.0..180.0) { "Longitude must be finite and in [-180, 180]" }
    }
}

// ---------------------------------------------------------------------------
// Bounded Network Repository
// ---------------------------------------------------------------------------

class OpenMeteoRepository(
    private val fetch: (URI) -> String = ::download,
    private val dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
    private val cache: PersistentOpenMeteoCache? = null
) {
    suspend fun loadCached(location: GeoLocation): OpenMeteoSnapshot? {
        val store = cache ?: return null
        return withContext(dispatcher) { store.read(location) }
    }

    suspend fun fetch(location: GeoLocation): OpenMeteoSnapshot = withContext(dispatcher) {
        val airUrl = OpenMeteoUrls.buildAirQualityUrl(location.latitude, location.longitude)
        val precipUrl = OpenMeteoUrls.buildPrecipitationUrl(location.latitude, location.longitude)

        // Fetch air quality (includes UV) — request 1
        val airResult = try {
            fetch(airUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

        // Fetch precipitation — request 2
        val precipResult = try {
            fetch(precipUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

        val nowIso = Clock.systemUTC().instant().toString()

        val airFeature = if (airResult == null) {
            AirQualityFeature(null, FeatureFreshness.UNAVAILABLE, null, "Air quality data unavailable")
        } else try {
            val readings = OpenMeteoParser.parseAirQuality(airResult)
            val values = listOf(readings.usAqi, readings.pm25, readings.pm10, readings.ozone,
                readings.nitrogenDioxide, readings.sulphurDioxide, readings.carbonMonoxide)
            if (values.all { it == null }) {
                AirQualityFeature(readings, FeatureFreshness.UNAVAILABLE, null, "No air quality values reported for this location")
            } else {
                runCatching { cache?.write(location, nowIso, airResult) }
                AirQualityFeature(readings, FeatureFreshness.FRESH, nowIso, null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AirQualityFeature(null, FeatureFreshness.UNAVAILABLE, null, "Air quality parse error: ${e.message}")
        }

        val uvFeature = if (airResult == null) {
            UvFeature(null, null, FeatureFreshness.UNAVAILABLE, null, "UV data unavailable")
        } else try {
            val (time, uv) = OpenMeteoParser.parseUv(airResult)
            if (uv != null) UvFeature(uv, time, FeatureFreshness.FRESH, nowIso, null)
            else UvFeature(null, time, FeatureFreshness.UNAVAILABLE, nowIso, "UV index not available")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            UvFeature(null, null, FeatureFreshness.UNAVAILABLE, null, "UV parse error: ${e.message}")
        }

        val precipFeature = if (precipResult == null) {
            PrecipitationFeature(emptyList(), FeatureFreshness.UNAVAILABLE, null, null, "Precipitation data unavailable")
        } else try {
            val parsed = OpenMeteoParser.parsePrecipitation(precipResult)
            if (parsed.points.isEmpty()) {
                PrecipitationFeature(emptyList(), FeatureFreshness.UNAVAILABLE, null, parsed.unit,
                    "No 15-minute precipitation values reported", parsed.timeZone)
            } else PrecipitationFeature(parsed.points, FeatureFreshness.FRESH, nowIso, parsed.unit, null, parsed.timeZone)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PrecipitationFeature(emptyList(), FeatureFreshness.UNAVAILABLE, null, null, "Precipitation parse error: ${e.message}")
        }

        OpenMeteoSnapshot(airQuality = airFeature, uv = uvFeature, precipitation = precipFeature)
    }

    companion object {
        private const val MAX_RESPONSE_BYTES = 256 * 1024 // 256 KiB
        private const val CONNECT_TIMEOUT_MS = 5000
        private const val READ_TIMEOUT_MS = 7000

        fun download(uri: URI): String {
            val host = uri.host?.lowercase(Locale.ROOT)
            val validPath = when (host) {
                "air-quality-api.open-meteo.com" -> uri.path == "/v1/air-quality"
                "api.open-meteo.com" -> uri.path == "/v1/forecast"
                else -> false
            }
            require(uri.scheme.equals("https", ignoreCase = true) && host != null && validPath &&
                (uri.port == -1 || uri.port == 443) && uri.userInfo == null && uri.fragment == null) {
                "Open-Meteo URL is not allowed"
            }
            val allowedHosts = setOf("air-quality-api.open-meteo.com", "api.open-meteo.com")
            require(host in allowedHosts) { "Host not allowed: $host" }

            val conn = uri.toURL().openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "GET"
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = READ_TIMEOUT_MS
                conn.instanceFollowRedirects = false
                conn.connect()

                val responseCode = conn.responseCode
                if (responseCode !in 200..299) {
                    throw RuntimeException("HTTP $responseCode")
                }

                val stream = conn.inputStream
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(4096)
                var totalRead = 0
                while (true) {
                    val n = stream.read(chunk)
                    if (n == -1) break
                    totalRead += n
                    if (totalRead > MAX_RESPONSE_BYTES) {
                        throw RuntimeException("Response exceeds 256 KiB limit")
                    }
                    buffer.write(chunk, 0, n)
                }
                stream.close()
                return buffer.toString(Charsets.UTF_8.name())
            } finally {
                conn.disconnect()
            }
        }
    }
}