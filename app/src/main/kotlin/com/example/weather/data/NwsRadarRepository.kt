package com.example.weather.data

import java.net.URI
import java.net.URISyntaxException
import java.util.concurrent.CancellationException

/**
 * Provides NWS radar image URLs and validation.
 */
object NwsRadarUrls {
    private val STATION_REGEX = Regex("^[A-Z0-9]{4}$")
    private val ALLOWED_REGIONS = setOf("UPPERMISSVLY", "CENTGRLAKES", "NORTHEAST", "SOUTHEAST", "SOUTHMISSVLY", "SOUTHPLAINS", "NORTHROCKIES", "SOUTHROCKIES", "PACNORTHWEST", "PACSOUTHWEST", "ALASKA", "HAWAII", "CARIB", "GUAM")
    private const val BASE_URL = "https://radar.weather.gov/ridge/standard/"

    /**
     * Validates and returns a station ID if it matches the pattern, otherwise null.
     */
    fun validStation(station: String?): String? {
        return station?.takeIf { STATION_REGEX.matches(it) }
    }

    /**
     * Provides a regional fallback based on location.
     */
    fun regionalFallback(location: GeoLocation): String {
        val lat = location.latitude; val lon = location.longitude
        if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return "UPPERMISSVLY"
        return when {
            lat >= 50 -> "ALASKA"
            lat <= 23 && lon <= -150 -> "HAWAII"
            lat <= 20 && lon >= 140 -> "GUAM"
            lat <= 22 && lon >= -70 -> "CARIB"
            lon < -116 && lat >= 42 -> "PACNORTHWEST"
            lon < -111 && lat < 42 -> "PACSOUTHWEST"
            lon < -100 && lat >= 41 -> "NORTHROCKIES"
            lon < -100 -> "SOUTHROCKIES"
            lon < -95 && lat < 37 -> "SOUTHPLAINS"
            lon < -86 && lat >= 38 -> "UPPERMISSVLY"
            lon < -84 && lat < 38 -> "SOUTHMISSVLY"
            lon < -80 && lat >= 37 -> "CENTGRLAKES"
            lat >= 38.5 -> "NORTHEAST"
            else -> "SOUTHEAST"
        }
    }

    /**
     * Constructs a radar image URI for a given station or region.
     */
    fun imageUri(stationOrRegion: String, animated: Boolean = false, frame: Int = 0): URI {
        val id = validStation(stationOrRegion) ?: stationOrRegion.takeIf { it in ALLOWED_REGIONS }
            ?: throw IllegalArgumentException("Invalid station or region")
        require(frame in 0..9) { "Frame must be between 0 and 9" }

        val suffix = if (animated) "_loop.gif" else "_${frame}.gif"
        return URI.create("$BASE_URL$id$suffix")
    }

    /**
     * Validates that the URI is an allowed radar image.
     */
    fun validateImageUri(uri: URI): Boolean {
        val path = uri.rawPath ?: return false
        return uri.scheme.equals("https", true) && uri.host.equals("radar.weather.gov", true) &&
            (uri.port == -1 || uri.port == 443) && uri.userInfo == null && uri.query == null && uri.fragment == null &&
            !path.contains("..") && Regex("^/ridge/standard/(?:[A-Z0-9]{4}|UPPERMISSVLY|CENTGRLAKES|NORTHEAST|SOUTHEAST|SOUTHMISSVLY|SOUTHPLAINS|NORTHROCKIES|SOUTHROCKIES|PACNORTHWEST|PACSOUTHWEST|ALASKA|HAWAII|CARIB|GUAM)_(?:[0-9]|loop)\\.gif$").matches(path)
    }
}

/**
 * Represents an NWS radar image.
 */
data class NwsRadarImage(
    val bytes: ByteArray,
    val fetchedAtMillis: Long,
    val station: String?,
    val region: String
)

/**
 * Repository for fetching NWS radar images.
 */
class NwsRadarRepository(
    private val imageFetcher: suspend (URI) -> ByteArray,
    private val stationFetcher: suspend (URI) -> String,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private var latestRequestId: Long = 0L

    /**
     * Begins a new request and tracks the latest request ID.
     */
    fun beginRequest(requestId: Long) {
        latestRequestId = requestId
    }

    /**
     * Ensures the request is still current.
     */
    private fun requireCurrent(requestId: Long) {
        if (requestId != latestRequestId) {
            throw CancellationException("Request $requestId is obsolete")
        }
    }

    /**
     * Loads the radar image for a given location.
     */
    suspend fun load(location: GeoLocation, requestId: Long, frame: Int = 0, animated: Boolean = false): NwsRadarImage {
        requireCurrent(requestId)

        val lat = location.latitude.takeIf { it.isFinite() && it in -90.0..90.0 }
            ?: throw IllegalArgumentException("Invalid latitude")
        val lon = location.longitude.takeIf { it.isFinite() && it in -180.0..180.0 }
            ?: throw IllegalArgumentException("Invalid longitude")
        val station = try {
            val pointsUri = URI.create("https://api.weather.gov/points/${"%.4f".format(java.util.Locale.US, lat)},${"%.4f".format(java.util.Locale.US, lon)}")
            val stationJson = stationFetcher(pointsUri)
            val parsed = org.json.JSONObject(stationJson).optJSONObject("properties")?.optString("radarStation")
            NwsRadarUrls.validStation(parsed)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }

        requireCurrent(requestId)

        val region = NwsRadarUrls.regionalFallback(location)
        val imageUri = NwsRadarUrls.imageUri(station ?: region, animated = animated, frame = frame)
        require(NwsRadarUrls.validateImageUri(imageUri)) { "Untrusted radar URL" }

        requireCurrent(requestId)

        val imageBytes = imageFetcher(imageUri)
        require(imageBytes.size <= 2 * 1024 * 1024 && imageBytes.isNotEmpty()) {
            "Invalid image size"
        }
        require(imageBytes.take(6).toByteArray().contentEquals("GIF87a".toByteArray()) || imageBytes.take(6).toByteArray().contentEquals("GIF89a".toByteArray())) {
            "Invalid GIF header"
        }

        requireCurrent(requestId)

        return NwsRadarImage(
            bytes = imageBytes,
            fetchedAtMillis = clock(),
            station = station,
            region = region
        )
    }

}
