package com.example.weather.data

import org.junit.Assert.assertEquals
import org.junit.Test

class NwsObservationLiveUnitsTest {
    @Test fun acceptsWmoPercentAndAngleUnits() {
        val json = """{"properties":{"timestamp":"2026-12-06T20:00:00Z","relativeHumidity":{"value":62.0,"unitCode":"wmoUnit:percent"},"windDirection":{"value":270.0,"unitCode":"wmoUnit:degree_(angle)"}}}"""
        val result = NwsObservationParser.parseLatest(json, "KDSM")
        assertEquals(62.0, result.relativeHumidityPercent!!, 0.001)
        assertEquals(270.0, result.windDirectionDegrees!!, 0.001)
    }
}
