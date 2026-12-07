package com.example.weather.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.weather.data.AlertsSnapshot
import com.example.weather.data.GeoLocation
import com.example.weather.data.NwsAlertsRepository
import com.example.weather.data.NwsWeatherRepository
import com.example.weather.data.OpenMeteoRepository
import com.example.weather.data.OpenMeteoSnapshot
import com.example.weather.data.ObservationSnapshot
import com.example.weather.data.NwsObservationRepository
import com.example.weather.data.PlaceSearchRepository
import com.example.weather.data.PlaceSearchResult
import com.example.weather.data.WeatherSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ForecastUiState(
  val snapshot: WeatherSnapshot? = null, val isLoading: Boolean = true, val isRefreshing: Boolean = false,
  val errorMessage: String? = null, val alerts: AlertsSnapshot? = null, val alertsLoading: Boolean = true,
  val location: GeoLocation = NwsWeatherRepository.DEFAULT_LOCATION, val searchQuery: String = "",
  val searchResults: List<PlaceSearchResult> = emptyList(), val isSearching: Boolean = false, val searchError: String? = null,
  val openMeteo: OpenMeteoSnapshot? = null, val openMeteoLoading: Boolean = false,
  val observation: ObservationSnapshot? = null, val observationLoading: Boolean = false,
  val gridLoading: Boolean = false, val gridUnavailable: Boolean = false,
)

class MainScreenViewModel(
  private val repository: NwsWeatherRepository,
  location: GeoLocation = NwsWeatherRepository.DEFAULT_LOCATION,
  private val onFreshWeather: () -> Unit = {},
  private val alertsRepository: NwsAlertsRepository? = null,
  private val placeSearchRepository: PlaceSearchRepository? = null,
  private val openMeteoRepository: OpenMeteoRepository? = null,
  private val observationRepository: NwsObservationRepository? = null,
) : ViewModel() {
  private val _uiState = MutableStateFlow(ForecastUiState(location = location))
  val uiState: StateFlow<ForecastUiState> = _uiState.asStateFlow()
  private var generation = 0
  private var searchGeneration = 0
  private var weatherJob: Job? = null
  private var alertsJob: Job? = null
  private var conditionsJob: Job? = null
  private var observationJob: Job? = null
  private var gridJob: Job? = null
  private var searchJob: Job? = null

  init { loadSelectedLocation() }
  private fun loadSelectedLocation() {
    val token = generation; val place = _uiState.value.location
    viewModelScope.launch {
      val cached = repository.loadCached(place)
      val cachedOpenMeteo = openMeteoRepository?.loadCached(place)
      if (token != generation) return@launch
      if (cached != null || cachedOpenMeteo != null) {
        _uiState.value = _uiState.value.copy(
          snapshot = cached ?: _uiState.value.snapshot,
          openMeteo = cachedOpenMeteo ?: _uiState.value.openMeteo,
          isLoading = cached == null && _uiState.value.snapshot == null
        )
      }
      refresh()
    }
  }
  fun selectLocation(place: GeoLocation) {
    if (_uiState.value.location == place) return
    generation++; weatherJob?.cancel(); gridJob?.cancel(); alertsJob?.cancel(); conditionsJob?.cancel(); observationJob?.cancel(); searchGeneration++; searchJob?.cancel()
    _uiState.value = _uiState.value.copy(location = place, snapshot = null, alerts = null, alertsLoading = true, isLoading = true,
      isRefreshing = false, errorMessage = null, searchResults = emptyList(), searchError = null, searchQuery = "",
      openMeteo = null, openMeteoLoading = false, observation = null, observationLoading = false)
    loadSelectedLocation()
  }
  fun updateSearchQuery(query: String) {
    searchGeneration++
    searchJob?.cancel()
    _uiState.value = _uiState.value.copy(searchQuery = query, searchResults = emptyList(), searchError = null, isSearching = false)
  }
  fun searchPlaces() {
    val source = placeSearchRepository ?: return
    val query = _uiState.value.searchQuery.trim(); searchJob?.cancel()
    val request = ++searchGeneration
    searchJob = viewModelScope.launch {
      _uiState.value = _uiState.value.copy(isSearching = true, searchError = null, searchResults = emptyList())
      try {
        val results = source.search(query)
        if (request == searchGeneration && _uiState.value.searchQuery.trim() == query) _uiState.value = _uiState.value.copy(searchResults = results, isSearching = false,
          searchError = if (results.isEmpty()) "No US places found. Try a city or ZIP code." else null)
      } catch (cancelled: CancellationException) { throw cancelled }
      catch (error: Exception) { if (request == searchGeneration && _uiState.value.searchQuery.trim() == query) _uiState.value = _uiState.value.copy(isSearching = false,
        searchError = error.message ?: "Place search failed. Check your connection and try again.") }
    }
  }
  fun refreshAlerts() {
    val source = alertsRepository
    if (source == null) {
      _uiState.value = _uiState.value.copy(alerts = AlertsSnapshot(emptyList(), null, false, unavailable = true), alertsLoading = false)
      return
    }
    val token = generation; val place = _uiState.value.location; alertsJob?.cancel()
    _uiState.value = _uiState.value.copy(alertsLoading = true)
    alertsJob = viewModelScope.launch {
      try { val result = source.fetch(place); if (token == generation) _uiState.value = _uiState.value.copy(alerts = result, alertsLoading = false) }
      catch (cancelled: CancellationException) { throw cancelled }
      catch (_: Exception) { if (token == generation) _uiState.value = _uiState.value.copy(alerts = AlertsSnapshot(emptyList(), null, false, unavailable = true), alertsLoading = false) }
    }
  }
  private fun refreshOpenMeteo(token: Int, place: GeoLocation) {
    val source = openMeteoRepository ?: return
    conditionsJob?.cancel()
    val existing = _uiState.value.openMeteo
    _uiState.value = _uiState.value.copy(openMeteo = existing, openMeteoLoading = true)
    conditionsJob = viewModelScope.launch {
      try {
        val result = source.fetch(place)
        if (token == generation && _uiState.value.location == place) {
          _uiState.value = _uiState.value.copy(openMeteo = result, openMeteoLoading = false)
          if (result.airQuality.freshness == com.example.weather.data.FeatureFreshness.FRESH) {
            onFreshWeather()
          }
        }
      } catch (cancelled: CancellationException) { throw cancelled }
      catch (_: Exception) {
        if (token == generation && _uiState.value.location == place) {
          _uiState.value = _uiState.value.copy(openMeteoLoading = false)
        }
      }
    }
  }

private fun refreshObservation(token: Int, place: GeoLocation) {
    val source = observationRepository ?: return
    observationJob?.cancel()
    _uiState.value = _uiState.value.copy(observation = null, observationLoading = true)
    observationJob = viewModelScope.launch {
      try {
        val result = source.fetch(place)
        if (token == generation && _uiState.value.location == place) _uiState.value = _uiState.value.copy(observation = result, observationLoading = false)
      } catch (cancelled: CancellationException) { throw cancelled }
      catch (_: Exception) {
        if (token == generation && _uiState.value.location == place) _uiState.value = _uiState.value.copy(observation = null, observationLoading = false)
      }
    }
  }

  fun refresh() {
    val token = generation; val place = _uiState.value.location; weatherJob?.cancel(); gridJob?.cancel(); refreshAlerts()
    _uiState.value = _uiState.value.copy(gridLoading = false, gridUnavailable = false, snapshot = _uiState.value.snapshot?.copy(gridForecast = null))
    refreshOpenMeteo(token, place)
    refreshObservation(token, place)
    weatherJob = viewModelScope.launch {
      _uiState.value = _uiState.value.copy(isLoading = _uiState.value.snapshot == null, isRefreshing = true, errorMessage = null)
      try {
        val snapshot = repository.fetchWeather(place)
        if (token != generation) return@launch
        _uiState.value = _uiState.value.copy(snapshot = snapshot, isLoading = false, isRefreshing = false,
          errorMessage = if (snapshot.isStale) snapshot.staleReason else null,
          gridLoading = !snapshot.isStale, gridUnavailable = snapshot.isStale)
        if (!snapshot.isStale) {
          onFreshWeather()
          gridJob = viewModelScope.launch {
            val grid = repository.fetchGridForecast(snapshot.gridForecastUri, snapshot.periods)
            if (token == generation && _uiState.value.location == place) {
              _uiState.value = _uiState.value.copy(snapshot = _uiState.value.snapshot?.copy(gridForecast = grid),
                gridLoading = false, gridUnavailable = grid == null)
            }
          }
        }
      } catch (cancelled: CancellationException) { throw cancelled }
      catch (error: Exception) { if (token == generation) _uiState.value = _uiState.value.copy(isLoading = false, isRefreshing = false,
        errorMessage = error.message ?: "Unable to load weather") }
    }
  }
}
