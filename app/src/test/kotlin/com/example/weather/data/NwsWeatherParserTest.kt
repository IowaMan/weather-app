package com.example.weather.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Unit tests for [NwsWeatherParser.parseHourly].
 *
 * The parser turns the NWS "properties.forecastHourly" GeoJSON feature into an
 * [NwsHourlyForecast] whose [NwsHourlyForecast.periods] list holds one
 * [NwsHourlyPeriod] per forecast period.
 *
 * NOTE: The GeoJSON `geometry` (a Polygon) is intentionally kept in the fixtures
 * to mirror the real NWS payload, but it must NEVER be interpreted as latitude /
 * longitude. The parser only reads `properties.periods[*]`.
 */
class NwsWeatherParserTest {

    // A realistic NWS forecastHourly feature. The Polygon geometry is present but
    // must be ignored by the parser (never treated as lat/lon).
    private val hourlyJson = """
    {
      "type": "Feature",
      "geometry": {
        "type": "Polygon",
        "coordinates": [
          [
            [-180.0, -90.0],
            [-180.0, 90.0],
            [180.0, 90.0],
            [180.0, -90.0],
            [-180.0, -90.0]
          ]
        ]
      },
      "properties": {
        "updated": "2024-01-01T00:00:00+00:00",
        "periods": [
          {
            "number": 1,
            "startTime": "2024-01-01T01:00:00-05:00",
            "endTime": "2024-01-01T02:00:00-05:00",
            "isDaytime": true,
            "temperature": 21,
            "temperatureUnit": "F",
            "windSpeed": "18 mph",
            "windDirection": "NNW",
            "shortForecast": "Mostly Clear",
            "detailedForecast": "Mostly clear, with a low around 21."
          }
        ]
      }
    }
    """.trimIndent()

    @Test
    fun `parseHourly parses a single period with exact fields`() {
        val result = NwsWeatherParser.parseHourly(hourlyJson)
        assertNotNull("parseHourly must return a non-null result", result)

        val periods = result.periods
        assertEquals("expected exactly one period", 1, periods.size)

        val period = periods.single()

        // Exact timestamps preserved verbatim from the JSON.
        assertEquals("2024-01-01T01:00:00-05:00", period.startTimeIso)
        assertEquals("2024-01-01T02:00:00-05:00", period.endTimeIso)

        // Temperature compared as a Double.
        assertEquals(21.0, period.temperature!!, 0.0)
        assertEquals("F", period.temperatureUnit)

        // Wind fields preserved verbatim.
        assertEquals("18 mph", period.windSpeed)
        assertEquals("NNW", period.windDirection)

        assertEquals("Mostly Clear", period.shortForecast)
        assertEquals("Mostly clear, with a low around 21.", period.detailedForecast)
    }

    @Test
    fun `parseHourly accepts a null endTime as nullable`() {
        val json = JSONObject(hourlyJson)
        val periodObj = json.getJSONObject("properties")
            .getJSONArray("periods")
            .getJSONObject(0)
        periodObj.put("endTime", JSONObject.NULL)

        val result = NwsWeatherParser.parseHourly(json.toString())
        val period = result.periods.single()

        assertEquals("2024-01-01T01:00:00-05:00", period.startTimeIso)
        assertNull("a null endTime must be accepted as null", period.endTimeIso)
    }

    @Test
    fun `parseHourly accepts a missing endTime as nullable`() {
        val json = JSONObject(hourlyJson)
        val periodObj = json.getJSONObject("properties")
            .getJSONArray("periods")
            .getJSONObject(0)
        periodObj.remove("endTime")

        val result = NwsWeatherParser.parseHourly(json.toString())
        val period = result.periods.single()

        assertEquals("2024-01-01T01:00:00-05:00", period.startTimeIso)
        assertNull("a missing endTime must be accepted as null", period.endTimeIso)
    }

    @Test
    fun `parseHourly keeps optional fields nullable when absent`() {
        val json = JSONObject(
            """
            {
              "type": "Feature",
              "geometry": {
                "type": "Polygon",
                "coordinates": [[[0.0, 0.0], [0.0, 1.0], [1.0, 1.0], [1.0, 0.0], [0.0, 0.0]]]
              },
              "properties": {
                "periods": [
                  {
                    "startTime": "2024-01-01T01:00:00-05:00",
                    "endTime": "2024-01-01T02:00:00-05:00"
                  }
                ]
              }
            }
            """.trimIndent()
        )

        val result = NwsWeatherParser.parseHourly(json.toString())
        val period = result.periods.single()

        assertEquals("2024-01-01T01:00:00-05:00", period.startTimeIso)
        assertEquals("2024-01-01T02:00:00-05:00", period.endTimeIso)

        // Optional fields absent -> null.
        assertNull("temperature should be null when absent", period.temperature)
        assertNull("temperatureUnit should be null when absent", period.temperatureUnit)
        assertNull("windSpeed should be null when absent", period.windSpeed)
        assertNull("windDirection should be null when absent", period.windDirection)
        assertNull("shortForecast should be null when absent", period.shortForecast)
        assertNull("detailedForecast should be null when absent", period.detailedForecast)
    }

    @Test
    fun `parseHourly preserves explicit null optional fields`() {
        val json = JSONObject(hourlyJson)
        val periodObj = json.getJSONObject("properties")
            .getJSONArray("periods")
            .getJSONObject(0)
        periodObj.put("temperature", JSONObject.NULL)
        periodObj.put("temperatureUnit", JSONObject.NULL)
        periodObj.put("windSpeed", JSONObject.NULL)
        periodObj.put("windDirection", JSONObject.NULL)
        periodObj.put("shortForecast", JSONObject.NULL)
        periodObj.put("detailedForecast", JSONObject.NULL)

        val period = NwsWeatherParser.parseHourly(json.toString()).periods.single()
        assertNull(period.temperature)
        assertNull(period.temperatureUnit)
        assertNull(period.windSpeed)
        assertNull(period.windDirection)
        assertNull(period.shortForecast)
        assertNull(period.detailedForecast)
    }

    @Test
    fun `parseHourly fails when periods array is absent`() {
        val json = """
            {"type":"Feature","properties":{"updated":"2024-01-01T00:00:00+00:00"}}
        """.trimIndent()
        try {
            NwsWeatherParser.parseHourly(json)
            fail("missing periods must fail")
        } catch (expected: IllegalArgumentException) {
            assertNotNull(expected)
        }
    }

    @Test
    fun `parseHourly fails when required startTime is missing`() {
        val json = """
            {"type":"Feature","properties":{"periods":[{"endTime":"2024-01-01T02:00:00-05:00"}]}}
        """.trimIndent()
        try {
            NwsWeatherParser.parseHourly(json)
            fail("missing startTime must fail")
        } catch (expected: IllegalArgumentException) {
            assertNotNull(expected)
        }
    }

    @Test
    fun `parseHourly rejects wrong typed windDirection`() {
        val json = JSONObject(hourlyJson)
        val periodObj = json.getJSONObject("properties")
            .getJSONArray("periods")
            .getJSONObject(0)
        periodObj.put("windDirection", 42)

        try {
            NwsWeatherParser.parseHourly(json.toString())
            fail("wrong-typed windDirection must fail")
        } catch (expected: IllegalArgumentException) {
            assertNotNull(expected)
        }
    }

    @Test
    fun `parseHourly throws on malformed JSON`() {
        val malformed = "{ this is not valid json ]["
        try {
            NwsWeatherParser.parseHourly(malformed)
            fail("expected malformed JSON to raise an exception")
        } catch (expected: Exception) {
            // Any exception (JSONException, etc.) is acceptable for malformed input.
            assertNotNull(expected)
        }
    }
}