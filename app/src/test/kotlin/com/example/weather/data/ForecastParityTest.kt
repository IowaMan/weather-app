package com.example.weather.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForecastParityTest {
    private fun period(start: String, temp: Double? = null, pop: Double? = null) = NwsHourlyPeriod(
        start, null, temp, "F", null, null, null, null, pop, if (pop == null) null else "wmoUnit:percent"
    )

    @Test fun `groups periods by selected location timezone rather than UTC or device zone`() {
        val periods = listOf(period("2025-01-02T04:30:00Z"), period("2025-01-02T04:50:00Z"))
        val days = groupForecastDays(periods, "America/New_York")
        assertEquals(1, days.size)
        assertEquals("2025-01-01", days.single().date.toString())
    }

    @Test fun `groups DST fall-back repeated wall-clock hours on same calendar day`() {
        val periods = listOf(period("2025-11-02T05:30:00Z"), period("2025-11-02T06:30:00Z"))
        val days = groupForecastDays(periods, "America/New_York")
        assertEquals(1, days.size)
        assertEquals(2, days.single().periods.size)
        assertEquals("2025-11-02", days.single().date.toString())
    }

    @Test fun `missing or invalid timezone uses explicit UTC not device timezone`() {
        val period = period("2025-01-02T00:30:00Z")
        assertEquals("2025-01-02", groupForecastDays(listOf(period), null).single().date.toString())
        assertEquals("2025-01-02", groupForecastDays(listOf(period), "not/a-zone").single().date.toString())
    }

    @Test fun `parses nested probability values including zero and null`() {
        val json = """{"properties":{"periods":[
          {"startTime":"2025-01-01T00:00:00Z","probabilityOfPrecipitation":{"value":0,"unitCode":"wmoUnit:percent"}},
          {"startTime":"2025-01-01T01:00:00Z","probabilityOfPrecipitation":{"value":null,"unitCode":"wmoUnit:percent"}},
          {"startTime":"2025-01-01T02:00:00Z","probabilityOfPrecipitation":null}
        ]}}"""
        val periods = NwsWeatherParser.parseHourly(json).periods
        assertEquals(0.0, periods[0].precipitationProbability!!, 0.0)
        assertEquals("wmoUnit:percent", periods[0].precipitationProbabilityUnit)
        assertNull(periods[1].precipitationProbability)
        assertNull(periods[2].precipitationProbability)
    }

    @Test fun `rejects malformed precipitation object and preserves missing temperature`() {
        val malformed = """{"properties":{"periods":[{"startTime":"2025-01-01T00:00:00Z","probabilityOfPrecipitation":{"value":"20"}}]}}"""
        try { NwsWeatherParser.parseHourly(malformed); throw AssertionError("expected strict number validation") }
        catch (_: IllegalArgumentException) { }
        val missing = NwsWeatherParser.parseHourly("""{"properties":{"periods":[{"startTime":"2025-01-01T00:00:00Z","temperature":null}]}}""").periods.single()
        assertNull(missing.temperature)
    }
}
