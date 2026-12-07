package com.example.weather.data

data class GeoLocation(
    val latitude: Double,
    val longitude: Double,
    val name: String? = null
)

enum class WeatherDataSource {
    NETWORK,
    CACHE
}

data class WeatherSnapshot(
    val location: GeoLocation,
    val periods: List<NwsHourlyPeriod>,
    val fetchedAtIso: String,
    val source: WeatherDataSource,
    val isStale: Boolean,
    val staleReason: String? = null,
    val timeZoneId: String? = null,
    val gridForecast: ForecastGridSnapshot? = null,
  /** Validated optional endpoint retained only in-memory for the foreground follow-up request. */
  val gridForecastUri: java.net.URI? = null
)

 data class WeatherCacheRecord(
    val location: GeoLocation,
    val fetchedAtIso: String,
    val hourlyForecastJson: String,
    val timeZoneId: String? = null
)