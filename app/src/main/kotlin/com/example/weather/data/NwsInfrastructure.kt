package com.example.weather.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/**
 * Concrete NWS HTTP transport backed by [HttpURLConnection].
 *
 * Performs no caching; every call issues a live GET against the NWS API.
 */
class UrlConnectionNwsHttpTransport : NwsHttpTransport {

    companion object {
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 10_000
        private const val MAX_BODY_BYTES = 512 * 1024 // 512 KiB
        private const val USER_AGENT = "WeatherApp/1.0 (https://github.com/IowaMan/weather-app)"
        private const val ACCEPT = "application/geo+json"
    }

    override suspend fun get(uri: URI): NwsHttpResponse = withContext(Dispatchers.IO) {
        validateAndRoute(uri)

        val connection = (uri.toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", ACCEPT)
        }

        try {
            val statusCode = connection.responseCode
            val stream = if (statusCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }

            val body = if (stream != null) {
                stream.use { readBounded(it) }
            } else {
                ""
            }

            NwsHttpResponse(statusCode = statusCode, body = body)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Validates that [uri] targets a recognized NWS endpoint path and delegates
     * to the appropriate validator. Throws [IOException] for unrecognized paths.
     */
    private fun validateAndRoute(uri: URI) {
        val path = uri.path ?: throw IOException("URI has no path: $uri")
        when {
            path.startsWith("/points/") -> NwsWeatherEndpoints.validatePointsUri(uri)
            path.matches(Regex("^/gridpoints/[A-Z]{3}/\\d+,\\d+/stations$")) -> NwsWeatherEndpoints.validateStationListUri(uri)
            path.startsWith("/gridpoints/") -> NwsWeatherEndpoints.validateHourlyUri(uri)
            path.matches(Regex("^/stations/[A-Z0-9_-]+/observations/latest$")) -> NwsWeatherEndpoints.validateLatestObservationUri(uri)
            path == "/alerts/active" -> NwsWeatherEndpoints.validateAlertsUri(uri)
            else -> throw IOException("Unrecognized NWS endpoint path: $path")
        }
    }

    /**
     * Reads the stream as UTF-8 text, enforcing a 512 KiB upper bound.
     *
     * @throws IOException if the stream exceeds [MAX_BODY_BYTES].
     */
    private fun readBounded(stream: java.io.InputStream): String {
        val buffer = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        var totalRead = 0
        while (true) {
            val bytesRead = stream.read(chunk)
            if (bytesRead == -1) break
            totalRead += bytesRead
            if (totalRead > MAX_BODY_BYTES) {
                throw IOException("Response body exceeds 512 KiB limit")
            }
            buffer.write(chunk, 0, bytesRead)
        }
        return buffer.toString("UTF-8")
    }
}