package com.example.weather.data

import java.net.URI
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class NwsAlertsRepositoryTest {
    private val now = Instant.parse("2025-01-02T03:00:00Z")
    private val location = GeoLocation(41.6, -93.6091, "Des Moines, IA")
    private val payload = """{"type":"FeatureCollection","features":[{"id":"https://api.weather.gov/alerts/urn:test","properties":{"severity":"Severe","headline":"Tornado Warning","description":"Take shelter now.","effective":"2025-01-02T02:00:00Z","expires":"2025-01-02T04:00:00Z"}}]}"""
    private class Cache(var record: AlertsCacheRecord? = null) : AlertsCache {
        override fun read() = record
        override fun write(record: AlertsCacheRecord) { this.record = record }
    }
    private fun repo(body: String, status: Int = 200, cache: Cache = Cache(), fail: Exception? = null) =
        NwsAlertsRepository(NwsHttpTransport { uri ->
            assertEquals("https://api.weather.gov/alerts/active?point=41.6000,-93.6091", uri.toString())
            fail?.let { throw it }
            NwsHttpResponse(status, body)
        }, cache, Clock.fixed(now, ZoneOffset.UTC))

    @Test fun successParsesSeverityDetailsAndCachesFreshTimestamp() = runBlocking {
        val cache = Cache()
        val result = repo(payload, cache = cache).fetch(location)
        assertEquals("Severe", result.alerts.single().severity)
        assertEquals("Tornado Warning", result.alerts.single().headline)
        assertEquals("Take shelter now.", result.alerts.single().description)
        assertEquals("2025-01-02T02:00:00Z", result.alerts.single().effective)
        assertEquals("2025-01-02T04:00:00Z", result.alerts.single().expires)
        assertEquals(now.toString(), result.fetchedAtIso)
        assertFalse(result.isStale)
        assertEquals(result.fetchedAtIso, cache.record?.fetchedAtIso)
    }

    @Test fun nullablePropertiesArePreservedAndExpiredAlertsAreFiltered() {
        val json = """{"features":[{"id":"x","properties":{"severity":null,"headline":null,"description":null,"effective":null,"expires":null}},{"id":"old","properties":{"expires":"2025-01-02T03:00:00Z"}}]}"""
        val parsed = NwsAlertsParser.parse(json, now)
        assertEquals(1, parsed.size)
        assertNull(parsed.single().severity); assertNull(parsed.single().headline)
        assertNull(parsed.single().description); assertNull(parsed.single().effective); assertNull(parsed.single().expires)
        assertFalse(parsed.single().expiryVerified)
    }

    @Test fun emptyFeaturesMeansNoActiveAlerts() = runBlocking {
        val result = repo("""{"type":"FeatureCollection","features":[]}""").fetch(location)
        assertTrue(result.alerts.isEmpty()); assertFalse(result.unavailable); assertFalse(result.isStale)
    }

    @Test fun httpErrorAndMalformedPayloadAreUnavailableWithoutCache() = runBlocking {
        assertTrue(repo("server error", status = 503).fetch(location).unavailable)
        assertTrue(repo("{broken").fetch(location).unavailable)
        val invalidExpiry = repo("""{"features":[{"id":"bad","properties":{"headline":"Unverified warning","expires":"not-a-time"}}]}""").fetch(location)
        assertFalse(invalidExpiry.unavailable)
        assertTrue(invalidExpiry.isPartial)
        assertFalse(invalidExpiry.alerts.single().expiryVerified)
    }

    @Test fun networkFailureUsesLastGoodAlertsWithOriginalTimestampAndExpirationFiltering() = runBlocking {
        val cache = Cache(AlertsCacheRecord(location.latitude, location.longitude, "2025-01-02T02:55:00Z", payload))
        val result = repo("", cache = cache, fail = java.io.IOException("offline")).fetch(location)
        assertTrue(result.isStale)
        assertEquals("2025-01-02T02:55:00Z", result.fetchedAtIso)
        assertEquals(1, result.alerts.size)
    }

    @Test fun mixedMalformedAndValidFeaturesPreserveWarningsAndMarkPartial() {
        val json = """{"features":[{"id":"valid","properties":{"severity":"Severe","headline":"Warning","expires":"2025-01-02T04:00:00-05:00"}},{"id":"bad-expiry","properties":{"headline":"Unverified warning","expires":"not-a-time"}},{"id":"bad-feature","properties":{"headline":42}}]}"""
        val parsed = NwsAlertsParser.parseDetailed(json, now)
        assertEquals(2, parsed.alerts.size)
        assertEquals("Warning", parsed.alerts[0].headline)
        assertTrue(parsed.alerts[0].expiryVerified)
        assertFalse(parsed.alerts[1].expiryVerified)
        assertTrue(parsed.isPartial)
    }

    @Test fun failedFetchWithoutCacheIsUnavailableAndEmptyFreshIsCurrent() = runBlocking {
        val offline = repo("", fail = java.io.IOException("offline")).fetch(location)
        assertTrue(offline.unavailable)
        assertTrue(offline.alerts.isEmpty())
        val freshEmpty = repo("""{"features":[]}""").fetch(location)
        assertFalse(freshEmpty.unavailable)
        assertFalse(freshEmpty.isStale)
        assertTrue(freshEmpty.alerts.isEmpty())
    }

    @Test fun staleEmptyAndExpiredOfflineAlertAreUnavailableNotAllClear() = runBlocking {
        val empty = Cache(AlertsCacheRecord(location.latitude, location.longitude, "2025-01-02T02:55:00Z", """{"features":[]}"""))
        assertTrue(repo("", cache = empty, fail = java.io.IOException()).fetch(location).isStale)
        val expiredPayload = """{"features":[{"id":"expired","properties":{"headline":"Prior warning","expires":"2025-01-02T02:59:00Z"}}]}"""
        val expired = Cache(AlertsCacheRecord(location.latitude, location.longitude, "2025-01-02T02:50:00Z", expiredPayload))
        val result = repo("", cache = expired, fail = java.io.IOException()).fetch(location)
        assertTrue(result.unavailable)
        assertTrue(result.alerts.isEmpty())
    }

    @Test fun cacheTtlFutureTimestampAndLocationMismatchFailClosed() = runBlocking {
        val emptyPayload = """{"features":[]}"""
        for (timestamp in listOf("2025-01-02T02:29:59Z", "2025-01-02T03:01:00Z")) {
            val cache = Cache(AlertsCacheRecord(location.latitude, location.longitude, timestamp, emptyPayload))
            assertTrue(repo("", cache = cache, fail = java.io.IOException()).fetch(location).unavailable)
        }
        val other = Cache(AlertsCacheRecord(40.0, -90.0, "2025-01-02T02:55:00Z", emptyPayload))
        assertTrue(repo("", cache = other, fail = java.io.IOException()).fetch(location).unavailable)
    }

    @Test fun stalePartialResponseRetainsValidAlertAndReportsIncomplete() = runBlocking {
        val mixed = """{"features":[{"id":"ok","properties":{"headline":"Warning","expires":"2025-01-02T04:00:00Z"}},{"id":"broken","properties":{"headline":7}}]}"""
        val cache = Cache(AlertsCacheRecord(location.latitude, location.longitude, "2025-01-02T02:55:00Z", mixed))
        val result = repo("", cache = cache, fail = java.io.IOException()).fetch(location)
        assertTrue(result.isStale)
        assertTrue(result.isPartial)
        assertEquals("Warning", result.alerts.single().headline)
    }

    @Test fun cancellationPropagates() = runBlocking {
        try { repo("", fail = CancellationException("cancel")).fetch(location); fail("cancellation swallowed") }
        catch (_: CancellationException) { }
    }

    @Test fun dedicatedEndpointIsNarrowAndRejectsExtraQueryOrUnsafeHost() {
        val uri = NwsWeatherEndpoints.alertsUri(location)
        assertEquals("/alerts/active", uri.path)
        assertEquals("point=41.6000,-93.6091", uri.query)
        for (bad in listOf("https://api.weather.gov/alerts/active?point=41.6000,-93.6091&status=actual", "https://evil.example/alerts/active?point=41.6000,-93.6091")) {
            try { NwsWeatherEndpoints.validateAlertsUri(URI(bad)); fail("accepted $bad") }
            catch (_: NwsUrlValidationException) { }
        }
    }
}
