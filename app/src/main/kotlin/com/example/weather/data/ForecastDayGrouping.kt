package com.example.weather.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException

data class NwsForecastDay(val date: LocalDate, val periods: List<NwsHourlyPeriod>)

/** Groups periods by start instant in the forecast location's NWS timezone. Missing/invalid zones use UTC, never device time. */
fun groupForecastDays(periods: List<NwsHourlyPeriod>, timeZoneId: String?): List<NwsForecastDay> {
    val zone = timeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.of("UTC")
    return periods.mapNotNull { period ->
        try { Instant.parse(period.startTimeIso).atZone(zone).toLocalDate() to period }
        catch (_: DateTimeParseException) { null }
    }.groupBy({ it.first }, { it.second }).toSortedMap()
        .map { (date, dayPeriods) -> NwsForecastDay(date, dayPeriods) }
}
