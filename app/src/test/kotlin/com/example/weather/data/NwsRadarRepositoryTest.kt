package com.example.weather.data

import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import org.junit.Assert.*
import org.junit.Test

class NwsRadarRepositoryTest {
  private val desMoines = GeoLocation(41.6, -93.6, "Des Moines, IA")
  @Test fun stationValidationAndStaticUrlsAreStrict() {
    assertEquals("KDMX", NwsRadarUrls.validStation("KDMX"))
    listOf("kdmx", " KDMX ", "DMX", "KDMX/", "KDMX.evil", "<script>", "ABCDE", "").forEach { assertNull(NwsRadarUrls.validStation(it)) }
    assertEquals("https://radar.weather.gov/ridge/standard/KDMX_0.gif", NwsRadarUrls.imageUri("KDMX").toString())
    assertEquals("https://radar.weather.gov/ridge/standard/KDMX_7.gif", NwsRadarUrls.imageUri("KDMX", frame = 7).toString())
    assertEquals("https://radar.weather.gov/ridge/standard/KDMX_loop.gif", NwsRadarUrls.imageUri("KDMX", animated = true).toString())
    assertTrue(NwsRadarUrls.validateImageUri(NwsRadarUrls.imageUri("KDMX")))
    assertFalse(NwsRadarUrls.validateImageUri(URI("https://radar.weather.gov.evil/ridge/standard/KDMX_0.gif")))
    assertFalse(NwsRadarUrls.validateImageUri(URI("https://radar.weather.gov/ridge/standard/../../evil.gif")))
  }
  @Test fun locationFallbackAndUnsafeCoordinates() {
    assertEquals("UPPERMISSVLY", NwsRadarUrls.regionalFallback(desMoines))
    assertEquals("PACNORTHWEST", NwsRadarUrls.regionalFallback(GeoLocation(47.6, -122.3)))
    assertEquals("UPPERMISSVLY", NwsRadarUrls.regionalFallback(GeoLocation(Double.NaN, 500.0)))
    var imageFetches = 0
    val repo = NwsRadarRepository({ imageFetches++; gif }, { "{}" })
    repo.beginRequest(1)
    try { runBlocking { repo.load(GeoLocation(999.0, 0.0), 1) }; fail("unsafe location accepted") } catch (_: IllegalArgumentException) { }
    assertEquals(0, imageFetches)
  }
  @Test fun invalidRadarStationFallsBackToFixedRegionalHost() = runBlocking {
    var requested: URI? = null
    val repo = NwsRadarRepository({ uri -> requested = uri; gif }, { "{\"properties\":{\"radarStation\":\"KDMX.evil\"}}" }, { 1234L })
    repo.beginRequest(1)
    val image = repo.load(desMoines, 1)
    assertNull(image.station)
    assertEquals("https://radar.weather.gov/ridge/standard/UPPERMISSVLY_0.gif", requested.toString())
    assertEquals(1234L, image.fetchedAtMillis)
  }
  @Test fun obsoleteLocationRequestCannotReturnImage() = runBlocking {
    val repo = NwsRadarRepository({ gif }, { delay(30); "{\"properties\":{\"radarStation\":\"KDMX\"}}" })
    repo.beginRequest(1)
    val old = async { repo.load(desMoines, 1) }
    delay(5); repo.beginRequest(2)
    try { old.await(); fail("old location request returned") } catch (_: CancellationException) { }
  }
  private val gif = "GIF89a".toByteArray(Charsets.US_ASCII) + ByteArray(8)
}
