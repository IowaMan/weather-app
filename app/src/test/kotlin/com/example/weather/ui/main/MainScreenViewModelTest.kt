package com.example.weather.ui.main

import com.example.weather.data.NwsAlertsRepository
import com.example.weather.data.AlertsCache
import com.example.weather.data.GeoLocation
import com.example.weather.data.AlertsCacheRecord
import com.example.weather.data.NwsHttpResponse
import com.example.weather.data.NwsWeatherRepository
import com.example.weather.data.OpenMeteoRepository
import com.example.weather.data.FeatureFreshness
import com.example.weather.data.WeatherCache
import com.example.weather.data.WeatherCacheRecord
import com.example.weather.data.NwsHttpTransport
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MainScreenViewModelTest {
  @Test fun coreForecastPublishesBeforeBlockedOptionalGridCompletes() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    Dispatchers.setMain(dispatcher)
    try {
      val gridStarted = CompletableDeferred<Unit>()
      val gridGate = CompletableDeferred<Unit>()
      var pointsCount = 0
      val points = """{"properties":{"forecastHourly":"https://api.weather.gov/gridpoints/DMX/68,60/forecast/hourly","forecastGridData":"https://api.weather.gov/gridpoints/DMX/68,60"}}"""
      val forecast = """{"properties":{"periods":[{"startTime":"2025-01-02T04:00:00Z","temperature":12,"temperatureUnit":"F","shortForecast":"Core forecast"}]}}"""
      val transport = NwsHttpTransport { uri: URI -> when {
        uri.path.startsWith("/points/") -> { pointsCount++; NwsHttpResponse(200, points) }
        uri.path.endsWith("/forecast/hourly") -> NwsHttpResponse(200, forecast)
        else -> { gridStarted.complete(Unit); gridGate.await(); NwsHttpResponse(503, "unavailable") }
      } }
      val repository = NwsWeatherRepository(transport, object : WeatherCache {
        override fun read(): WeatherCacheRecord? = null
        override fun write(record: WeatherCacheRecord) = Unit
      }, dispatcher = Dispatchers.Main)
      val vm = MainScreenViewModel(repository)
      runCurrent()
      assertEquals("Core forecast", vm.uiState.value.snapshot?.periods?.single()?.shortForecast)
      assertEquals(false, vm.uiState.value.isLoading)
      assertEquals(true, vm.uiState.value.gridLoading)
      gridStarted.await()
      gridGate.complete(Unit)
      advanceUntilIdle()
      assertEquals(true, vm.uiState.value.gridUnavailable)
      assertEquals("Core forecast", vm.uiState.value.snapshot?.periods?.single()?.shortForecast)
      assertEquals(1, pointsCount)
    } finally { Dispatchers.resetMain() }
  }

  @Test fun loadsForecastFromRepository() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    Dispatchers.setMain(dispatcher)
    try {
      val vm = MainScreenViewModel(repository())
      advanceUntilIdle()
      assertEquals("Sunny", vm.uiState.value.snapshot?.periods?.single()?.shortForecast)
      assertEquals(false, vm.uiState.value.isRefreshing)
      assertEquals(null, vm.uiState.value.errorMessage)
    } finally { Dispatchers.resetMain() }
  }

  @Test fun switchingLocationCancelsInFlightForecastAndNeverPublishesOldLocation() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    Dispatchers.setMain(dispatcher)
    try {
      val oldLocation = NwsWeatherRepository.DEFAULT_LOCATION
      val newLocation = com.example.weather.data.GeoLocation(40.7128, -74.0060, "New York, New York")
      val firstRequestStarted = CompletableDeferred<Unit>()
      val points = """{"properties":{"forecastHourly":"https://api.weather.gov/gridpoints/DMX/68,60/forecast/hourly"}}"""
      val forecast = """{"properties":{"periods":[{"startTime":"2025-01-02T04:00:00Z","temperature":12,"temperatureUnit":"F","shortForecast":"Snow"}]}}"""
      var held = false
      val transport = NwsHttpTransport { uri: URI ->
        if (uri.path.startsWith("/points/") && !held && uri.path.contains("41.6005")) {
          held = true
          firstRequestStarted.complete(Unit)
          CompletableDeferred<Unit>().await() // a cancellable in-flight old-place request
        }
        NwsHttpResponse(200, if (uri.path.startsWith("/points/")) points else forecast)
      }
      val cache = object : WeatherCache {
        override fun read(): WeatherCacheRecord? = null
        override fun write(record: WeatherCacheRecord) = Unit
      }
      val vm = MainScreenViewModel(NwsWeatherRepository(transport, cache, dispatcher = Dispatchers.Main), location = oldLocation)
      runCurrent()
      firstRequestStarted.await()
      vm.selectLocation(newLocation)
      advanceUntilIdle()
      assertEquals(newLocation, vm.uiState.value.location)
      assertEquals(newLocation, vm.uiState.value.snapshot?.location)
      assertEquals("Snow", vm.uiState.value.snapshot?.periods?.single()?.shortForecast)
    } finally { Dispatchers.resetMain() }
  }

  @Test fun switchingLocationClearsOldAlertsAndIgnoresLateOldLocationResponse() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    Dispatchers.setMain(dispatcher)
    try {
      val oldLocation = NwsWeatherRepository.DEFAULT_LOCATION
      val newLocation = GeoLocation(40.7128, -74.0060, "New York, New York")
      val oldRequestStarted = CompletableDeferred<Unit>()
      val oldGate = CompletableDeferred<Unit>()
      val alertTransport = NwsHttpTransport { uri: URI ->
        if (uri.path == "/alerts/active" && uri.query?.contains("41.6005") == true) {
          oldRequestStarted.complete(Unit)
          oldGate.await()
          NwsHttpResponse(200, """{"features":[{"id":"old","properties":{"headline":"OLD PLACE WARNING"}}]}""")
        } else NwsHttpResponse(200, """{"features":[]}""")
      }
      val alertCache = object : AlertsCache {
        override fun read(): AlertsCacheRecord? = null
        override fun write(record: AlertsCacheRecord) = Unit
      }
      val alerts = NwsAlertsRepository(alertTransport, alertCache, dispatcher = Dispatchers.Main)
      val vm = MainScreenViewModel(repository(), location = oldLocation, alertsRepository = alerts)
      runCurrent()
      oldRequestStarted.await()
      vm.selectLocation(newLocation)
      assertEquals(null, vm.uiState.value.alerts)
      advanceUntilIdle()
      assertEquals(newLocation, vm.uiState.value.location)
      assertEquals(false, vm.uiState.value.alerts?.isStale)
      assertEquals(emptyList<com.example.weather.data.NwsAlert>(), vm.uiState.value.alerts?.alerts)
      oldGate.complete(Unit)
    } finally { Dispatchers.resetMain() }
  }

  @Test fun openMeteoLateOldLocationResultCannotReplaceNewLocation() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    Dispatchers.setMain(dispatcher)
    val oldStarted = CountDownLatch(1)
    val releaseOld = CountDownLatch(1)
    val newFinished = CountDownLatch(1)
    val oldFinished = CountDownLatch(1)
    try {
      val old = NwsWeatherRepository.DEFAULT_LOCATION
      val selected = GeoLocation(40.7128, -74.0060, "New York, New York")
      val conditions = OpenMeteoRepository(fetch = { uri ->
        val oldRequest = uri.toString().contains("latitude=41.6005")
        if (oldRequest && uri.host == "air-quality-api.open-meteo.com") {
          oldStarted.countDown()
          check(releaseOld.await(5, TimeUnit.SECONDS))
          oldFinished.countDown()
        }
        if (!oldRequest && uri.host == "api.open-meteo.com") newFinished.countDown()
        if (uri.host == "air-quality-api.open-meteo.com") {
          val aqi = if (oldRequest) 31 else 77
          """{"timezone":"America/Chicago","current":{"time":"2025-01-02T03:00","us_aqi":$aqi,"pm2_5":1,"pm10":2,"ozone":3,"nitrogen_dioxide":4,"sulphur_dioxide":5,"carbon_monoxide":6,"uv_index":2}}"""
        } else """{"timezone":"America/Chicago","minutely_15":{"time":["2025-01-02T03:15"],"precipitation":[0]},"minutely_15_units":{"precipitation":"mm"}}"""
      })
      val vm = MainScreenViewModel(repository(), location = old, openMeteoRepository = conditions)
      runCurrent()
      assertTrue("old Open-Meteo request started", oldStarted.await(3, TimeUnit.SECONDS))
      vm.selectLocation(selected)
      runCurrent()
      assertTrue("new Open-Meteo request finished", newFinished.await(3, TimeUnit.SECONDS))
      val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
      while (vm.uiState.value.openMeteo == null && System.nanoTime() < deadline) {
        Thread.yield()
        runCurrent()
      }
      assertEquals(selected, vm.uiState.value.location)
      assertEquals(77.0, vm.uiState.value.openMeteo?.airQuality?.readings?.usAqi!!, 0.0)
      assertEquals(FeatureFreshness.FRESH, vm.uiState.value.openMeteo?.airQuality?.freshness)
      releaseOld.countDown()
      assertTrue("cancelled old transport returned", oldFinished.await(3, TimeUnit.SECONDS))
      runCurrent()
      assertEquals(selected, vm.uiState.value.location)
      assertEquals(77.0, vm.uiState.value.openMeteo?.airQuality?.readings?.usAqi!!, 0.0)
    } finally {
      releaseOld.countDown()
      Dispatchers.resetMain()
    }
  }

  private fun repository(): NwsWeatherRepository {
    val points = """{"properties":{"forecastHourly":"https://api.weather.gov/gridpoints/DMX/68,60/forecast/hourly"}}"""
    val forecast = """{"properties":{"periods":[{"startTime":"2025-01-02T04:00:00Z","temperature":21,"temperatureUnit":"F","shortForecast":"Sunny"}]}}"""
    var count = 0
    val transport = NwsHttpTransport { _: URI ->
      NwsHttpResponse(200, if (count++ == 0) points else forecast)
    }
    val cache = object : WeatherCache {
      override fun read(): WeatherCacheRecord? = null
      override fun write(record: WeatherCacheRecord) = Unit
    }
    return NwsWeatherRepository(transport, cache, dispatcher = Dispatchers.Main)
  }
}
