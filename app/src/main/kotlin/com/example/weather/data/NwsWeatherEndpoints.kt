package com.example.weather.data

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale
import org.json.JSONObject
import com.example.weather.data.GeoLocation

class NwsUrlValidationException(message: String) : IllegalArgumentException(message)

object NwsWeatherEndpoints {

    private const val NWS_HOST = "api.weather.gov"
    private const val NWS_SCHEME = "https"
    private const val NWS_PORT = 443

    fun pointsUri(location: GeoLocation): URI {
        val lat = location.latitude
        val lon = location.longitude

        if (!lat.isFinite() || lat < -90.0 || lat > 90.0) {
            throw NwsUrlValidationException("Invalid latitude: $lat")
        }
        if (!lon.isFinite() || lon < -180.0 || lon > 180.0) {
            throw NwsUrlValidationException("Invalid longitude: $lon")
        }

        val latStr = String.format(Locale.US, "%.4f", lat)
        val lonStr = String.format(Locale.US, "%.4f", lon)
        val raw = "$NWS_SCHEME://$NWS_HOST/points/$latStr,$lonStr"
        return toStrictUri(raw, "points")
    }

    fun alertsUri(location: GeoLocation): URI {
        if (!location.latitude.isFinite() || location.latitude !in -90.0..90.0 ||
            !location.longitude.isFinite() || location.longitude !in -180.0..180.0) {
            throw NwsUrlValidationException("Invalid alert coordinates")
        }
        val point = String.format(Locale.US, "%.4f,%.4f", location.latitude, location.longitude)
        val uri = URI("https://$NWS_HOST/alerts/active?point=$point")
        validateAlertsUri(uri)
        return uri
    }

    fun validateAlertsUri(uri: URI) {
        if (uri.scheme != NWS_SCHEME || !NWS_HOST.equals(uri.host, true) ||
            (uri.port != -1 && uri.port != NWS_PORT) || uri.userInfo != null || uri.fragment != null ||
            uri.rawPath != "/alerts/active") throw NwsUrlValidationException("Invalid NWS alerts URI")
        val query = uri.rawQuery ?: throw NwsUrlValidationException("Missing alerts point query")
        if (!Regex("^point=-?\\d+\\.\\d{4},-?\\d+\\.\\d{4}$").matches(query))
            throw NwsUrlValidationException("Invalid alerts point query")
        val parts = query.removePrefix("point=").split(",")
        val lat = parts[0].toDoubleOrNull(); val lon = parts[1].toDoubleOrNull()
        if (lat == null || lat !in -90.0..90.0 || lon == null || lon !in -180.0..180.0)
            throw NwsUrlValidationException("Alert coordinates out of range")
    }

    fun parseForecastHourly(pointsJson: String): URI {
        val obj = try {
            JSONObject(pointsJson)
        } catch (e: Exception) {
            throw IllegalArgumentException("Invalid points JSON: ${e.message}", e)
        }

        if (!obj.has("properties")) {
            throw IllegalArgumentException("Missing 'properties' in points JSON")
        }
        val props = obj.get("properties")
        if (props !is JSONObject) {
            throw IllegalArgumentException("'properties' is not a JSON object")
        }
        if (!props.has("forecastHourly")) {
            throw IllegalArgumentException("Missing 'forecastHourly' in properties")
        }
        val raw = props.get("forecastHourly")
        if (raw !is String) {
            throw IllegalArgumentException("'forecastHourly' is not a string")
        }
        if (raw.isBlank()) {
            throw IllegalArgumentException("'forecastHourly' is blank")
        }
        return toStrictUri(raw, "hourly")
    }

    fun validatePointsUri(uri: URI) {
        validateCommon(uri)
        val path = uri.normalizedPath()
        val pattern = Regex("^/points/(-?\\d+\\.\\d{4}),(-?\\d+\\.\\d{4})$")
        if (!pattern.matches(path)) {
            throw NwsUrlValidationException("Path does not match /points/{lat},{lon}: $path")
        }
    }

    fun validateHourlyUri(uri: URI) {
        validateCommon(uri)
        val path = uri.normalizedPath()
        val pattern = Regex("^/gridpoints/([A-Z]{3})/(\\d+),(\\d+)/forecast/hourly$")
        if (!pattern.matches(path)) {
            throw NwsUrlValidationException("Path does not match /gridpoints/{AAA}/{digits},{digits}/forecast/hourly: $path")
        }
    }

    fun validateStationListUri(uri: URI) {
        validateCommon(uri)
        if (!Regex("^/gridpoints/[A-Z]{3}/\\d+,\\d+/stations$").matches(uri.normalizedPath())) {
            throw NwsUrlValidationException("Invalid observation station list path")
        }
    }

    fun validateLatestObservationUri(uri: URI) {
        validateCommon(uri)
        if (!Regex("^/stations/[A-Z0-9_-]+/observations/latest$").matches(uri.normalizedPath())) {
            throw NwsUrlValidationException("Invalid latest observation path")
        }
    }

    private fun validateCommon(uri: URI) {
        if (!"https".equals(uri.scheme, ignoreCase = false)) {
            throw NwsUrlValidationException("Scheme must be https, got: ${uri.scheme}")
        }
        if (!NWS_HOST.equals(uri.host, ignoreCase = true)) {
            throw NwsUrlValidationException("Host must be $NWS_HOST, got: ${uri.host}")
        }
        val port = uri.port
        if (port != -1 && port != NWS_PORT) {
            throw NwsUrlValidationException("Port must be absent or 443, got: $port")
        }
        if (uri.userInfo != null) {
            throw NwsUrlValidationException("Userinfo is not allowed")
        }
        if (uri.query != null) {
            throw NwsUrlValidationException("Query is not allowed")
        }
        if (uri.fragment != null) {
            throw NwsUrlValidationException("Fragment is not allowed")
        }
        val rawPath = uri.rawPath ?: ""
        if (rawPath.contains("..")) {
            throw NwsUrlValidationException("Path traversal detected: $rawPath")
        }
    }

    private fun URI.normalizedPath(): String {
        val raw = this.rawPath ?: ""
        val normalized = URI(raw).normalize().toString()
        if (normalized != raw) {
            throw NwsUrlValidationException("Path is not normalized: $raw -> $normalized")
        }
        return raw
    }

    private fun toStrictUri(raw: String, kind: String): URI {
        val uri = try {
            URI(raw)
        } catch (e: URISyntaxException) {
            throw NwsUrlValidationException("Malformed $kind URL: ${e.message}")
        }
        return when (kind) {
            "points" -> { validatePointsUri(uri); uri }
            "hourly" -> { validateHourlyUri(uri); uri }
            else -> throw NwsUrlValidationException("Unknown kind: $kind")
        }
    }
}