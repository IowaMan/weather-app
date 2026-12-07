package com.example.weather.data

import java.io.File
import java.net.URI
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class NwsWeatherRepositoryTest {
    private val location = GeoLocation(43.6, -93.6, "Test, IA")
    private val instant = Instant.parse("2025-01-02T03:04:05Z")
    private val forecast = """{"properties":{"periods":[{"name":"Today","startTime":"2025-01-02T04:00:00-06:00","temperature":21,"temperatureUnit":"F","shortForecast":"Partly Cloudy","windSpeed":"18 mph","windDirection":"NNW"}]}}"""
    private val points = """{"properties":{"forecastHourly":"https://api.weather.gov/gridpoints/DMX/68,60/forecast/hourly","timeZone":"America/Chicago"}}"""

    @Test fun currentPeriodSkipsExpiredAndRequiresAValidCurrentInterval() {
        val expired = NwsHourlyPeriod("2025-01-02T00:00:00Z", "2025-01-02T01:00:00Z", 1.0, "F", null, null, "Past", null)
        val current = NwsHourlyPeriod("2025-01-02T02:00:00Z", "2025-01-02T04:00:00Z", 2.0, "F", null, null, "Now", null)
        val noEnd = current.copy(endTimeIso = null)
        assertEquals(current, currentPeriod(listOf(expired, current), Instant.parse("2025-01-02T03:00:00Z")))
        assertNull(currentPeriod(listOf(expired, noEnd), Instant.parse("2025-01-02T03:00:00Z")))
        assertNull(currentPeriod(listOf(expired), Instant.parse("2025-01-02T03:00:00Z")))
    }

    @Test fun independentRepositoriesSerializeRefreshAndCacheWrites() = runBlocking {
        val cache = MemoryCache()
        var active = 0
        var maxActive = 0
        val transport = object : NwsHttpTransport {
            override suspend fun get(uri: URI): NwsHttpResponse {
                active++
                maxActive = maxOf(maxActive, active)
                try {
                    kotlinx.coroutines.delay(20)
                    return NwsHttpResponse(200, if (uri.path.startsWith("/points/")) points else forecast)
                } finally { active-- }
            }
        }
        val first = repo(transport, cache)
        val second = repo(transport, cache)
        kotlinx.coroutines.coroutineScope {
            val a = async { first.fetchWeather(location) }
            val b = async { second.fetchWeather(location) }
            assertEquals(WeatherDataSource.NETWORK, a.await().source)
            assertEquals(WeatherDataSource.NETWORK, b.await().source)
        }
        assertEquals("all repository instances share refresh serialization", 1, maxActive)
        assertEquals(location, cache.record?.location)
    }

    @Test fun gridSuccessAndTimezoneAreReturnedAndTimezoneIsCached() = runBlocking {
        val pointsWithGrid = """{"properties":{"forecastHourly":"https://api.weather.gov/gridpoints/DMX/68,60/forecast/hourly","forecastGridData":"https://api.weather.gov/gridpoints/DMX/68,60","timeZone":"America/Chicago"}}"""
        val grid = """{"properties":{"apparentTemperature":{"uom":"wmoUnit:degC","values":[{"validTime":"2025-01-02T10:00:00Z/PT1H","value":0}]}}}"""
        val cache = MemoryCache()
        val transport = object : NwsHttpTransport {
            override suspend fun get(uri: URI): NwsHttpResponse = when {
                uri.path.startsWith("/points/") -> NwsHttpResponse(200, pointsWithGrid)
                uri.path.endsWith("/forecast/hourly") -> NwsHttpResponse(200, forecast)
                else -> NwsHttpResponse(200, grid)
            }
        }
        val result = repo(transport, cache).fetchWeather(location)
        val gridResult = repo(transport, cache).fetchGridForecast(result.gridForecastUri, result.periods)
        assertEquals("America/Chicago", result.timeZoneId)
        assertEquals(1, gridResult!!.readings.size)
        assertEquals(0.0, gridResult.readings.single().value!!, 0.0)
        assertEquals("America/Chicago", cache.record!!.timeZoneId)
        val cached = repo(Transport(failure = IllegalStateException("offline")), cache).fetchWeather(location)
        assertEquals("America/Chicago", cached.timeZoneId)
        assertEquals(instant.toString(), cached.fetchedAtIso)
    }

    @Test fun optionalGrid503DoesNotHideCoreForecast() = runBlocking {
        val pointsWithGrid = """{"properties":{"forecastHourly":"https://api.weather.gov/gridpoints/DMX/68,60/forecast/hourly","forecastGridData":"https://api.weather.gov/gridpoints/DMX/68,60"}}"""
        val transport = object : NwsHttpTransport {
            override suspend fun get(uri: URI): NwsHttpResponse = when {
                uri.path.startsWith("/points/") -> NwsHttpResponse(200, pointsWithGrid)
                uri.path.endsWith("/forecast/hourly") -> NwsHttpResponse(200, forecast)
                else -> NwsHttpResponse(503, "temporarily unavailable")
            }
        }
        val result = repo(transport, MemoryCache()).fetchWeather(location)
        val grid = repo(transport, MemoryCache()).fetchGridForecast(result.gridForecastUri, result.periods)
        assertEquals(WeatherDataSource.NETWORK, result.source)
        assertEquals("Partly Cloudy", result.periods.single().shortForecast)
        assertNull(result.gridForecast)
        assertNull(grid)
    }

    @Test fun networkFetchPersistsTimestampAndLocation() = runBlocking {
        val cache = MemoryCache()
        val result = repo(Transport(points, forecast), cache).fetchWeather(location)
        assertEquals(WeatherDataSource.NETWORK, result.source)
        assertEquals(instant.toString(), result.fetchedAtIso)
        assertEquals(location, cache.record!!.location)
        assertEquals(instant.toString(), cache.record!!.fetchedAtIso)
        assertEquals("Partly Cloudy", result.periods.single().shortForecast)
        assertEquals("America/Chicago", result.timeZoneId)
        assertEquals("America/Chicago", cache.record!!.timeZoneId)
    }

    @Test fun fileCacheRoundTripsLocationTimestampAndPayload() {
        val dir = java.nio.file.Files.createTempDirectory("weather-cache-test").toFile()
        try {
            val cache = PersistentWeatherCache(File(dir, "weather.json"))
            val record = WeatherCacheRecord(location, instant.toString(), forecast)
            cache.write(record)
            assertEquals(record, cache.read())
        } finally { dir.deleteRecursively() }
    }

    @Test fun absentAndCorruptFileCacheAreMisses() {
        val dir = java.nio.file.Files.createTempDirectory("weather-cache-test").toFile()
        try {
            val file = File(dir, "weather.json")
            val cache = PersistentWeatherCache(file)
            assertNull(cache.read())
            file.writeText("{not json")
            assertNull(cache.read())
        } finally { dir.deleteRecursively() }
    }

    @Test fun offlineFallsBackToMatchingCachedForecast() = runBlocking {
        val cache = MemoryCache(WeatherCacheRecord(location, instant.toString(), forecast))
        val result = repo(Transport(failure = IllegalStateException("offline")), cache).fetchWeather(location)
        assertEquals(WeatherDataSource.CACHE, result.source)
        assertTrue(result.isStale)
        assertEquals(instant.toString(), result.fetchedAtIso)
    }

    @Test fun cancellationPropagatesWithoutCacheRead() = runBlocking {
        val cache = MemoryCache()
        try { repo(Transport(failure = CancellationException("cancel")), cache).fetchWeather(location); fail() }
        catch (_: CancellationException) { }
        assertEquals(0, cache.reads)
    }

    @Test fun malformedPointsResponseUsesCacheButMaliciousUrlFailsClosed() = runBlocking {
        val cache = MemoryCache(WeatherCacheRecord(location, instant.toString(), forecast))
        val fallback = repo(Transport("not json", forecast), cache).fetchWeather(location)
        assertEquals(WeatherDataSource.CACHE, fallback.source)
        try {
            repo(Transport("""{"properties":{"forecastHourly":"https://evil.example/x"}}""", forecast), cache).fetchWeather(location)
            fail("unsafe endpoint must be rejected")
        } catch (_: NwsUrlValidationException) { }
    }

    @Test fun cacheWriteFailureKeepsFreshNetworkResultAndWarns() = runBlocking {
        val cache = object : WeatherCache {
            override fun read(): WeatherCacheRecord? = null
            override fun write(record: WeatherCacheRecord) { throw java.io.IOException("disk full") }
        }
        val result = repo(Transport(points, forecast), cache).fetchWeather(location)
        assertEquals(WeatherDataSource.NETWORK, result.source)
        assertFalse(result.isStale)
        assertNotNull(result.staleReason)
        assertTrue(result.staleReason!!.contains("could not save"))
    }

    private fun repo(transport: NwsHttpTransport, cache: WeatherCache) = NwsWeatherRepository(
        transport, cache, Clock.fixed(instant, ZoneOffset.UTC)
    )
    private class Transport(private val points: String = "", private val forecast: String = "", private val failure: Exception? = null) : NwsHttpTransport {
        private var count = 0
        override suspend fun get(uri: URI): NwsHttpResponse {
            failure?.let { throw it }
            return NwsHttpResponse(200, if (count++ == 0) points else forecast)
        }
    }
    private class MemoryCache(var record: WeatherCacheRecord? = null) : WeatherCache {
        var reads = 0
        override fun read(): WeatherCacheRecord? { reads++; return record }
        override fun write(record: WeatherCacheRecord) { this.record = record }
    }
}
