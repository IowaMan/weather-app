package com.example.weather.data

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.net.URI
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class NwsObservationTest {
    private val now = Instant.parse("2025-01-02T03:04:05Z")
    private val fixture = """{"type":"Feature","properties":{"station":"https://api.weather.gov/stations/KDSM","stationName":"Des Moines International Airport","timestamp":"2025-01-02T03:00:00+00:00","temperature":{"value":32.0,"unitCode":"wmoUnit:degF"},"dewpoint":{"value":0.0,"unitCode":"wmoUnit:degC"},"relativeHumidity":{"value":50.0,"unitCode":"wmoUnit:percent"},"windSpeed":{"value":10.0,"unitCode":"wmoUnit:km_h-1"},"windGust":{"value":20.0,"unitCode":"wmoUnit:km_h-1"},"windDirection":{"value":270.0,"unitCode":"wmoUnit:degree_(angle)"},"barometricPressure":{"value":1000.0,"unitCode":"wmoUnit:hPa"},"visibility":{"value":10000.0,"unitCode":"wmoUnit:m"},"precipitationLastHour":{"value":0.0,"unitCode":"wmoUnit:mm"},"heatIndex":{"value":null,"unitCode":"wmoUnit:degC"},"windChill":{"value":null,"unitCode":"wmoUnit:degC"}}}"""
    private fun clock() = Clock.fixed(now, ZoneOffset.UTC)

    @Test fun `parser converts actual NWS units and preserves measured zero`() {
        val o = NwsObservationParser.parseLatest(fixture, "KDSM")
        assertEquals(-0.0, o.temperatureC!!, 0.001)
        assertEquals(0.0, o.dewpointC!!, 0.0)
        assertEquals(50.0, o.relativeHumidityPercent!!, 0.0)
        assertEquals(10.0 / 3.6, o.windSpeedMps!!, 0.0001)
        assertEquals(20.0 / 3.6, o.windGustMps!!, 0.0001)
        assertEquals(270.0, o.windDirectionDegrees!!, 0.0)
        assertEquals(100000.0, o.barometricPressurePa!!, 0.0)
        assertEquals(10000.0, o.visibilityMeters!!, 0.0)
        assertEquals(0.0, o.precipitationLastHourMm!!, 0.0)
        assertNull(o.heatIndexC)
    }

    @Test fun `repository fetches the nearest validated station and records fresh observation`() = runBlocking {
        val calls = mutableListOf<URI>()
        val transport = NwsHttpTransport { uri ->
            calls += uri
            when {
                uri.path.startsWith("/points/") -> NwsHttpResponse(200, """{"properties":{"observationStations":"https://api.weather.gov/gridpoints/DMX/74,50/stations"}}""")
                uri.path == "/gridpoints/DMX/74,50/stations" -> NwsHttpResponse(200, """{"observationStations":["https://api.weather.gov/stations/KDSM","https://api.weather.gov/stations/KADU"]}""")
                else -> NwsHttpResponse(200, fixture)
            }
        }
        val result = NwsObservationRepository(transport, clock()).fetch(GeoLocation(41.6, -93.6, "Des Moines"))
        assertEquals(listOf("/points/41.6000,-93.6000", "/gridpoints/DMX/74,50/stations", "/stations/KDSM/observations/latest"), calls.map { it.path })
        assertEquals(FeatureFreshness.FRESH, result.freshness)
        assertEquals("NWS station KDSM", result.source)
        assertEquals("2025-01-02T03:00:00+00:00", result.observation?.observedAtIso)
        assertEquals("Des Moines International Airport", result.observation?.stationName)
    }

    @Test fun `stale observation is not exposed as current readings`() = runBlocking {
        val stale = fixture.replace("2025-01-02T03:00:00+00:00", "2025-01-02T00:00:00+00:00")
        val transport = NwsHttpTransport { uri -> when (uri.path) {
            "/points/41.6000,-93.6000" -> NwsHttpResponse(200, """{"properties":{"observationStations":"https://api.weather.gov/gridpoints/DMX/74,50/stations"}}""")
            "/gridpoints/DMX/74,50/stations" -> NwsHttpResponse(200, """{"observationStations":["https://api.weather.gov/stations/KDSM"]}""")
            else -> NwsHttpResponse(200, stale)
        } }
        val result = NwsObservationRepository(transport, clock()).fetch(GeoLocation(41.6, -93.6))
        assertEquals(FeatureFreshness.STALE, result.freshness)
        assertNull(result.observation)
    }

    @Test fun `optional observation failures stay unavailable and cancellation propagates`() = runBlocking {
        val failed = NwsObservationRepository(NwsHttpTransport { throw IllegalStateException("offline") }, clock())
            .fetch(GeoLocation(41.6, -93.6))
        assertEquals(FeatureFreshness.UNAVAILABLE, failed.freshness)
        assertNull(failed.observation)
        try {
            NwsObservationRepository(NwsHttpTransport { throw CancellationException("cancel") }, clock()).fetch(GeoLocation(41.6, -93.6))
            fail("cancellation must propagate")
        } catch (_: CancellationException) { }
    }

    @Test fun `station-list network failure leaves observation unavailable without requesting a station`() = runBlocking {
        val calls = mutableListOf<URI>()
        val transport = NwsHttpTransport { uri ->
            calls += uri
            if (uri.path.startsWith("/points/")) NwsHttpResponse(200, """{"properties":{"observationStations":"https://api.weather.gov/gridpoints/DMX/74,50/stations"}}""")
            else NwsHttpResponse(503, "service unavailable")
        }
        val result = NwsObservationRepository(transport, clock()).fetch(GeoLocation(41.6, -93.6))
        assertEquals(FeatureFreshness.UNAVAILABLE, result.freshness)
        assertNull(result.observation)
        assertEquals(listOf("/points/41.6000,-93.6000", "/gridpoints/DMX/74,50/stations"), calls.map { it.path })
    }

    @Test fun `untrusted station urls are never followed`() = runBlocking {
        val transport = NwsHttpTransport { uri -> when (uri.path) {
            "/points/41.6000,-93.6000" -> NwsHttpResponse(200, """{"properties":{"observationStations":"https://api.weather.gov/gridpoints/DMX/74,50/stations"}}""")
            "/gridpoints/DMX/74,50/stations" -> NwsHttpResponse(200, """{"observationStations":["https://evil.example/stations/KDSM"]}""")
            else -> throw AssertionError("must not follow untrusted station URL")
        } }
        val result = NwsObservationRepository(transport, clock()).fetch(GeoLocation(41.6, -93.6))
        assertEquals(FeatureFreshness.UNAVAILABLE, result.freshness)
    }
}
