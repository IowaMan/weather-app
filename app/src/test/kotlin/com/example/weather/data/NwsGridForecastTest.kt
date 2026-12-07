package com.example.weather.data

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class NwsGridForecastTest {
    private val periods = listOf(
        NwsHourlyPeriod("2026-11-01T05:00:00Z", "2026-11-01T06:00:00Z", null, null, null, null, null, null),
        NwsHourlyPeriod("2026-11-01T06:00:00Z", "2026-11-01T07:00:00Z", null, null, null, null, null, null)
    )

    @Test fun parsesLiveShapedIntervalsAndKeepsZero() {
        val json = """{"properties":{
          "apparentTemperature":{"uom":"wmoUnit:degC","values":[{"validTime":"2026-11-01T05:00:00+00:00/PT1H","value":0}]},
          "windGust":{"uom":"wmoUnit:km_h-1","values":[{"validTime":"2026-11-01T05:30:00+00:00/PT2H","value":18}]},
          "skyCover":{"uom":"wmoUnit:percent","values":[{"validTime":"2026-11-01T06:00:00+00:00/PT1H","value":50}]},
          "snowfallAmount":{"uom":"wmoUnit:mm","values":[{"validTime":"2026-11-01T05:00:00+00:00/PT2H","value":4}]},
          "quantitativePrecipitation":{"uom":"wmoUnit:mm","values":[{"validTime":"2026-11-01T05:00:00+00:00/PT2H","value":8}]}}}"""
        val parsed = NwsGridParser.parse(json, periods).readings
        assertEquals(8, parsed.size)
        val zero = parsed.single { it.metric == GridMetric.APPARENT_TEMPERATURE }
        assertEquals(0.0, zero.value!!, 0.0)
        assertEquals(Instant.parse("2026-11-01T05:00:00Z"), zero.hourStart)
        val precipitation = parsed.filter { it.metric == GridMetric.QUANTITATIVE_PRECIPITATION }
        assertEquals(2, precipitation.size)
        assertTrue(precipitation.all { it.value == 8.0 && it.end == Instant.parse("2026-11-01T07:00:00Z") })
        assertEquals(2, parsed.filter { it.metric == GridMetric.WIND_GUST }.size)
    }

    @Test fun nullIsUnknownAndUnsupportedUnitIsSkipped() {
        val json = """{"properties":{
          "apparentTemperature":{"uom":"wmoUnit:degC","values":[{"validTime":"2026-11-01T05:00:00+00:00/PT1H","value":null}]},
          "windGust":{"uom":"wmoUnit:km_h-1","values":[{"validTime":"2026-11-01T05:00:00+00:00/PT1H","value":null}]},
          "skyCover":{"uom":"wmoUnit:degF","values":[{"validTime":"2026-11-01T05:00:00+00:00/PT1H","value":21}]}}}"""
        assertTrue(NwsGridParser.parse(json, periods).readings.isEmpty())
    }

    @Test fun intervalRejectsMalformedTimeAndEndpointRejectsUnsafeUrl() {
        assertThrows(IllegalArgumentException::class.java) {
            NwsGridParser.parse("""{"properties":{"skyCover":{"uom":"wmoUnit:percent","values":[{"validTime":"bad/PT1H","value":1}]}}}""", periods)
        }
        assertThrows(Exception::class.java) {
            NwsGridEndpoints.parseForecastGrid("""{"properties":{"forecastGridData":"https://evil.example/gridpoints/DMX/74,50"}}""")
        }
    }
}