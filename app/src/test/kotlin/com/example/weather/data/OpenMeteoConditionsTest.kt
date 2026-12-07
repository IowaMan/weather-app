package com.example.weather.data

import java.net.URI
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OpenMeteoConditionsTest {
  private val airJson = """{"timezone":"America/Chicago","current":{"time":"2025-01-02T03:15","us_aqi":0,"pm2_5":null,"pm10":12.5,"ozone":4,"nitrogen_dioxide":null,"sulphur_dioxide":0,"carbon_monoxide":321},"current_units":{"us_aqi":"US AQI","pm2_5":"μg/m³","pm10":"μg/m³","ozone":"μg/m³","nitrogen_dioxide":"μg/m³","sulphur_dioxide":"μg/m³","carbon_monoxide":"μg/m³"}}"""
  private val uvJson = """{"current":{"time":"2025-01-02T03:15","uv_index":0.0}}"""
  private val precipJson = """{"timezone":"America/Chicago","minutely_15":{"time":["2025-01-02T03:15","2025-01-02T03:30","2025-01-02T03:45","2025-01-02T04:00"],"precipitation":[0.0,null,0.4,0.8]},"minutely_15_units":{"precipitation":"mm"}}"""

  @Test fun parsesPartialAirValuesAndKeepsNullDistinctFromZeroWithUnitsAndTime() {
    val value = OpenMeteoParser.parseAirQuality(airJson)
    assertEquals(0.0, value.usAqi!!, 0.0)
    assertNull(value.pm25)
    assertEquals(12.5, value.pm10!!, 0.0)
    assertEquals(0.0, value.sulphurDioxide!!, 0.0)
    assertEquals("μg/m³", value.units["pm10"])
    assertEquals("2025-01-02T03:15", value.validTime)
    assertEquals("America/Chicago", value.timeZone)
  }

  @Test fun missingReadingsRemainMissingAndInvalidNumbersAreRejected() {
    val partial = OpenMeteoParser.parseAirQuality("""{"current":{"time":"2025-01-02T03:00","us_aqi":null}}""")
    assertNull(partial.usAqi)
    assertNull(partial.pm25)
    assertThrows(IllegalArgumentException::class.java) {
      OpenMeteoParser.parseAirQuality("""{"current":{"us_aqi":"unknown"}}""")
    }
  }

  @Test fun parsesUvAndQuarterHourPrecipitationWithTheirValidTimesAndUnits() {
    val (time, uv) = OpenMeteoParser.parseUv(uvJson)
    assertEquals("2025-01-02T03:15", time)
    assertEquals(0.0, uv!!, 0.0)
    val parsed = OpenMeteoParser.parsePrecipitation(precipJson)
    assertEquals("mm", parsed.unit)
    assertEquals(3, parsed.points.size)
    assertEquals("America/Chicago", parsed.timeZone)
    assertEquals(0.0, parsed.points[0].amount, 0.0)
    assertEquals("2025-01-02T03:45", parsed.points[1].time)
    assertEquals(0.4, parsed.points[1].amount, 0.0)
  }

  @Test fun failedHttpRequestDoesNotBlockOtherFeaturesAndRequestsContainNoKey() = runBlocking {
    val requested = mutableListOf<URI>()
    val repository = OpenMeteoRepository(fetch = { uri ->
      requested += uri
      when (uri.host) {
        "air-quality-api.open-meteo.com" -> airJson.replace("\"time\":\"2025-01-02T03:15\",\"us_aqi\":0", "\"time\":\"2025-01-02T03:15\",\"us_aqi\":0,\"uv_index\":0.0")
        else -> throw java.io.IOException("HTTP 503")
      }
    })
    val result = repository.fetch(GeoLocation(41.6, -93.6, "Des Moines"))
    assertEquals(2, requested.size)
    assertTrue(requested.all { it.scheme == "https" && !it.toString().contains("apikey") })
    assertEquals(FeatureFreshness.FRESH, result.airQuality.freshness)
    assertEquals(FeatureFreshness.FRESH, result.uv.freshness)
    assertEquals(FeatureFreshness.UNAVAILABLE, result.precipitation.freshness)
  }

  @Test fun successfulPrecipitationSurvivesNullAirFeatures() = runBlocking {
    val repository = OpenMeteoRepository(fetch = { uri ->
      if (uri.host == "air-quality-api.open-meteo.com") """{"current":{"time":"2025-01-02T03:15","us_aqi":null,"uv_index":null}}"""
      else precipJson
    })
    val result = repository.fetch(GeoLocation(41.6, -93.6))
    assertEquals(FeatureFreshness.FRESH, result.precipitation.freshness)
    assertEquals(FeatureFreshness.UNAVAILABLE, result.uv.freshness)
    assertNull(result.airQuality.readings?.usAqi)
  }

  @Test fun allNullProviderFieldsAreUnavailableNotAZeroOrFreshAllClear() = runBlocking {
    val repository = OpenMeteoRepository(fetch = { uri ->
      if (uri.host == "air-quality-api.open-meteo.com") """{"timezone":"America/Chicago","current":{"time":"2025-01-02T03:15","us_aqi":null,"pm2_5":null,"pm10":null,"ozone":null,"nitrogen_dioxide":null,"sulphur_dioxide":null,"carbon_monoxide":null,"uv_index":null}}"""
      else """{"timezone":"America/Chicago","minutely_15":{"time":["2025-01-02T03:15"],"precipitation":[null]},"minutely_15_units":{"precipitation":"mm"}}"""
    })
    val result = repository.fetch(GeoLocation(41.6, -93.6))
    assertEquals(FeatureFreshness.UNAVAILABLE, result.airQuality.freshness)
    assertNull(result.airQuality.readings?.usAqi)
    assertEquals(FeatureFreshness.UNAVAILABLE, result.uv.freshness)
    assertEquals(FeatureFreshness.UNAVAILABLE, result.precipitation.freshness)
    assertTrue(result.precipitation.points.isEmpty())
  }

  @Test fun coordinateFormattingIsLocaleIndependentAndInvalidCoordinatesRejected() {
    val uri = OpenMeteoUrls.buildAirQualityUrl(41.6, -93.6)
    assertTrue(uri.toString().contains("latitude=41.6000&longitude=-93.6000"))
    assertTrue(uri.toString().contains("current=us_aqi,pm2_5,pm10,ozone,nitrogen_dioxide,sulphur_dioxide,carbon_monoxide,uv_index"))
    assertThrows(IllegalArgumentException::class.java) { OpenMeteoUrls.buildPrecipitationUrl(Double.NaN, 0.0) }
  }
}
