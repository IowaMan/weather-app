package com.example.weather.ui.main

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.example.weather.R
import com.example.weather.data.NwsHourlyPeriod
import com.example.weather.data.NwsAlertsRepository
import com.example.weather.data.NwsWeatherRepository
import com.example.weather.data.PersistentAlertsCache
import com.example.weather.data.PersistentWeatherCache
import com.example.weather.data.OpenMeteoRepository
import com.example.weather.data.NwsObservationRepository
import com.example.weather.data.NwsStationObservation
import com.example.weather.data.OpenMeteoSnapshot
import com.example.weather.data.FeatureFreshness
import com.example.weather.data.OpenMeteoPlaceSearchRepository
import com.example.weather.data.SelectedPlaceStore
import com.example.weather.data.GeoLocation
import com.example.weather.data.ForegroundLocationResolver
import com.example.weather.data.UrlConnectionNwsHttpTransport
import com.example.weather.data.WeatherDataSource
import com.example.weather.data.currentPeriod
import com.example.weather.data.groupForecastDays
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.example.weather.ui.theme.LocalWeatherTokens
import com.example.weather.ui.theme.SkyCondition
import com.example.weather.ui.theme.ThemeMode
import com.example.weather.ui.theme.ThemePreferenceStore
import com.example.weather.ui.theme.WeatherTokens
import com.example.weather.ui.theme.WeatherTheme
import com.example.weather.ui.theme.skyConditionForForecast
import com.example.weather.ui.theme.weatherTokens
import com.example.weather.sync.SyncPolicy
import com.example.weather.sync.SyncSettingsStore
import com.example.weather.widget.WeatherWidgetProvider
import java.io.File
import java.time.Instant
import kotlinx.coroutines.launch

private val ThemeChoices = listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.OLED, ThemeMode.WEATHER)

@Composable
fun MainScreen(
  onItemClick: (NavKey) -> Unit = {},
  modifier: Modifier = Modifier,
  injectedViewModel: MainScreenViewModel? = null,
) {
  val context = LocalContext.current
  val repository = remember(context) {
    NwsWeatherRepository(UrlConnectionNwsHttpTransport(), PersistentWeatherCache(File(context.filesDir, "weather_cache.json")))
  }
  val openMeteoRepository = remember { OpenMeteoRepository() }
  val observationRepository = remember { NwsObservationRepository(UrlConnectionNwsHttpTransport()) }
  val alertsRepository = remember(context) {
    NwsAlertsRepository(UrlConnectionNwsHttpTransport(), PersistentAlertsCache(File(context.filesDir, "alerts_cache.json")))
  }
  val actualViewModel: MainScreenViewModel = injectedViewModel ?: viewModel {
    MainScreenViewModel(repository, location = SelectedPlaceStore.selected(context), onFreshWeather = { WeatherWidgetProvider.refresh(context) },
      alertsRepository = alertsRepository, placeSearchRepository = OpenMeteoPlaceSearchRepository(), openMeteoRepository = openMeteoRepository,
        observationRepository = observationRepository)
  }
  val state by actualViewModel.uiState.collectAsStateWithLifecycle()
  ForecastScreen(state, actualViewModel, context, modifier)
}

@Composable
private fun ForecastScreen(state: ForecastUiState, viewModel: MainScreenViewModel, context: android.content.Context, modifier: Modifier = Modifier) {
  var syncSettings by remember(context) { mutableStateOf(SyncSettingsStore.read(context)) }
  var selectedMode by remember(context) { mutableStateOf(ThemePreferenceStore.read(context)) }
  var locationDialog by remember { mutableStateOf(false) }
  val darkSystem = androidx.compose.foundation.isSystemInDarkTheme()
  val sky = skyConditionForForecast(currentPeriod(state.snapshot?.periods.orEmpty(), Instant.now())?.shortForecast)
  val tokens = weatherTokens(selectedMode, darkSystem, sky)
  CompositionLocalProvider(LocalWeatherTokens provides tokens) {
    val t = LocalWeatherTokens.current
    Surface(modifier = modifier.fillMaxSize(), color = t.bg) {
      BoxWithConstraints(Modifier.fillMaxSize().background(t.bg)) {
        val expanded = maxWidth >= 840.dp
        if (expanded) {
          Row(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Column(Modifier.weight(0.42f).fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
              Header(state.location, t) { locationDialog = true }
              Hero(state, sky, t)
              ObservationCard(state.observation, state.observationLoading, t)
              AlertsSection(state, context, t)
              OpenMeteoCards(state.openMeteo, state.openMeteoLoading, t)
              RadarSection(state.location, t)
              ThemePicker(selectedMode, t) { mode ->
                selectedMode = mode
                ThemePreferenceStore.save(context, mode)
              }
              SyncControls(syncSettings, context) { syncSettings = it }
              Text("Periodic updates may be delayed by Android battery management.", color = t.muted, style = MaterialTheme.typography.bodySmall)
            }
            Column(Modifier.weight(0.58f).fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
              Text("Hourly forecast", style = MaterialTheme.typography.titleLarge, color = t.ink, fontWeight = FontWeight.SemiBold)
              ForecastPeriods(state.snapshot?.periods.orEmpty(), state.snapshot?.timeZoneId, state.snapshot?.gridForecast?.readings.orEmpty(), t)
              GridStatus(state, t)
              state.snapshot?.let { SnapshotStatus(state, t) }
              if (state.isLoading && state.snapshot == null) LoadingState(t)
              state.errorMessage?.let { Text(it, color = t.ink, modifier = Modifier.card(t).padding(16.dp)) }
              RefreshButton(state, viewModel::refresh, t)
            }
          }
        } else {
          Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Spacer(Modifier.height(4.dp))
            Header(state.location, t) { locationDialog = true }
            Hero(state, sky, t)
            ObservationCard(state.observation, state.observationLoading, t)
            AlertsSection(state, context, t)
            OpenMeteoCards(state.openMeteo, state.openMeteoLoading, t)
            RadarSection(state.location, t)
            state.errorMessage?.let { Text(it, color = t.ink, modifier = Modifier.card(t).padding(16.dp)) }
            if (state.isLoading && state.snapshot == null) LoadingState(t)
            Text("Hourly forecast", style = MaterialTheme.typography.titleLarge, color = t.ink, fontWeight = FontWeight.SemiBold)
            ForecastPeriods(state.snapshot?.periods.orEmpty(), state.snapshot?.timeZoneId, state.snapshot?.gridForecast?.readings.orEmpty(), t)
            GridStatus(state, t)
            state.snapshot?.let { SnapshotStatus(state, t) }
            RefreshButton(state, viewModel::refresh, t)
            ThemePicker(selectedMode, t) { mode ->
              selectedMode = mode
              ThemePreferenceStore.save(context, mode)
            }
            SyncControls(syncSettings, context) { syncSettings = it }
            Text("Periodic updates may be delayed by Android battery management.", color = t.muted, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(20.dp))
          }
        }
      }
    }
    if (locationDialog) LocationPickerDialog(state, viewModel, context, onDismiss = { locationDialog = false })
  }
}

@Composable private fun Header(location: GeoLocation, t: WeatherTokens, onLocationClick: () -> Unit) {
  Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
    Text(stringResource(R.string.app_name), color = t.ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    TextButton(onClick = onLocationClick) { Text("⌖ ${location.name ?: "Des Moines, IA"}", color = t.muted, style = MaterialTheme.typography.labelSmall) }
  }
}

@Composable private fun LocationPickerDialog(state: ForecastUiState, viewModel: MainScreenViewModel, context: android.content.Context, onDismiss: () -> Unit) {
  val saved = SelectedPlaceStore.saved(context)
  val scope = rememberCoroutineScope()
  var locationMessage by remember { mutableStateOf<String?>(null) }
  var resolvingLocation by remember { mutableStateOf(false) }
  val useLocation: () -> Unit = {
    resolvingLocation = true
    locationMessage = "Getting a current fix… This request runs only while the app is open."
    scope.launch {
      try {
        val place = ForegroundLocationResolver(context).resolve()
        SelectedPlaceStore.select(context, place)
        viewModel.selectLocation(place)
        WeatherWidgetProvider.refresh(context)
        locationMessage = "Selected coordinates are saved for weather and widget use. Tap Use current location again to update them."
        resolvingLocation = false
      } catch (error: com.example.weather.data.LocationTimeoutException) {
        locationMessage = error.message
        resolvingLocation = false
      } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
      } catch (error: Exception) {
        locationMessage = error.message ?: "Location unavailable. Search for a city or ZIP code instead."
        resolvingLocation = false
      }
    }
  }
  val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
    if (grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true || grants[Manifest.permission.ACCESS_FINE_LOCATION] == true) useLocation()
    else { resolvingLocation = false; locationMessage = "Location permission declined. You can still search for a city or ZIP code." }
  }
  AlertDialog(onDismissRequest = onDismiss, title = { Text("Choose a US location") }, text = {
    Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("Current location is requested only after you tap below. Approximate location is enough. Weather is fetched for the selected coordinates; they remain selected until you change them. No background location tracking.", style = MaterialTheme.typography.bodySmall)
      TextButton(enabled = !resolvingLocation, onClick = {
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (coarse || fine) useLocation() else locationPermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
      }) { Text(if (resolvingLocation) "Getting location…" else "Use current location") }
      locationMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
      OutlinedTextField(value = state.searchQuery, onValueChange = viewModel::updateSearchQuery, label = { Text("City or ZIP code") }, singleLine = true)
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = viewModel::searchPlaces, enabled = !state.isSearching && state.searchQuery.trim().length >= 2) { Text(if (state.isSearching) "Searching…" else "Search") }
        if (state.isSearching) CircularProgressIndicator(modifier = Modifier.height(20.dp))
      }
      state.searchError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
      state.searchResults.forEach { result -> TextButton(onClick = {
        SelectedPlaceStore.select(context, result.location)
        viewModel.selectLocation(result.location)
        WeatherWidgetProvider.refresh(context)
        onDismiss()
      }) { Text(result.location.name ?: "US location") } }
      if (saved.isNotEmpty()) {
        Text("SAVED PLACES", style = MaterialTheme.typography.labelMedium)
        saved.forEach { place -> TextButton(onClick = {
          SelectedPlaceStore.select(context, place); viewModel.selectLocation(place); WeatherWidgetProvider.refresh(context); onDismiss()
        }) { Text(place.name ?: "Saved location") } }
      }
      TextButton(onClick = {
        SelectedPlaceStore.restoreDefault(context)
        viewModel.selectLocation(NwsWeatherRepository.DEFAULT_LOCATION)
        WeatherWidgetProvider.refresh(context); onDismiss()
      }) { Text("Use default · Des Moines, IA") }
    }
  }, confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } })
}

@Composable private fun Hero(state: ForecastUiState, sky: SkyCondition, t: WeatherTokens) {
  Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text(state.location.name ?: "Des Moines, IA", color = t.ink, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
    Text(sky.name.lowercase().replaceFirstChar { it.uppercase() }, color = t.accent, style = MaterialTheme.typography.labelLarge)
    val current = currentPeriod(state.snapshot?.periods.orEmpty(), Instant.now())
    current?.let { period ->
      Text(period.shortForecast ?: "Forecast available", color = t.ink, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
      period.temperature?.let { temp -> Text("${temp.toInt()}°${period.temperatureUnit.orEmpty()}", color = t.ink, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Light) }
    } ?: Text("Weather outlook", color = t.ink, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
  }
}

@Composable private fun ObservationCard(snapshot: com.example.weather.data.ObservationSnapshot?, loading: Boolean, t: WeatherTokens) {
  val observation = snapshot?.observation
  Column(Modifier.fillMaxWidth().card(t).padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
    Text("Latest station observation · NWS", color = t.ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    Text(when {
      loading -> "Loading nearby station reading…"
      snapshot?.freshness == FeatureFreshness.FRESH -> "Observed · ${snapshot.source ?: "NWS"}"
      snapshot?.freshness == FeatureFreshness.STALE -> "Station report is stale; readings hidden"
      else -> "Current station observation unavailable"
    }, color = t.muted, style = MaterialTheme.typography.bodySmall)
    if (observation != null && snapshot?.freshness == FeatureFreshness.FRESH) {
      val readings = listOf(
        "Temperature" to observation.temperatureC?.let { "${displayValue(it)} °C" },
        "Dew point" to observation.dewpointC?.let { "${displayValue(it)} °C" },
        "Humidity" to observation.relativeHumidityPercent?.let { "${displayValue(it)}%" },
        "Wind" to observation.windSpeedMps?.let { "${displayValue(it)} m/s" },
        "Gust" to observation.windGustMps?.let { "${displayValue(it)} m/s" },
        "Pressure" to observation.barometricPressurePa?.let { "${displayValue(it)} Pa" },
        "Visibility" to observation.visibilityMeters?.let { "${displayValue(it)} m" },
        "Precipitation (last hour)" to observation.precipitationLastHourMm?.let { "${displayValue(it)} mm" }
      ).filter { it.second != null }
      readings.forEach { (label, value) -> Text("$label · $value", color = t.ink, style = MaterialTheme.typography.bodySmall) }
      Text("${observation.stationName ?: observation.stationId} · ${observation.observedAtIso} UTC · Source: National Weather Service (api.weather.gov)", color = t.muted, style = MaterialTheme.typography.labelSmall)
    } else if (snapshot?.message != null) {
      Text(snapshot.message, color = t.muted, style = MaterialTheme.typography.bodySmall)
    }
  }
}

@Composable private fun OpenMeteoCards(snapshot: OpenMeteoSnapshot?, loading: Boolean, t: WeatherTokens) {
  val air = snapshot?.airQuality
  val readings = air?.readings
  Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text("Air quality · Open-Meteo", color = t.ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    Column(Modifier.fillMaxWidth().card(t).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Text(featureLabel(air?.freshness, loading), color = t.muted, style = MaterialTheme.typography.labelSmall)
      readings?.usAqi?.let { Text("U.S. AQI  ${displayValue(it)}", color = t.ink, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) }
      listOf(
        "PM2.5" to (readings?.pm25?.let { "${displayValue(it)} ${readings.units["pm2_5"].orEmpty()}" }),
        "PM10" to (readings?.pm10?.let { "${displayValue(it)} ${readings.units["pm10"].orEmpty()}" }),
        "Ozone" to (readings?.ozone?.let { "${displayValue(it)} ${readings.units["ozone"].orEmpty()}" }),
        "NO₂" to (readings?.nitrogenDioxide?.let { "${displayValue(it)} ${readings.units["nitrogen_dioxide"].orEmpty()}" }),
        "SO₂" to (readings?.sulphurDioxide?.let { "${displayValue(it)} ${readings.units["sulphur_dioxide"].orEmpty()}" }),
        "CO" to (readings?.carbonMonoxide?.let { "${displayValue(it)} ${readings.units["carbon_monoxide"].orEmpty()}" }),
      ).forEach { (label, value) -> Text("$label · ${value ?: "Not reported"}", color = t.ink, style = MaterialTheme.typography.bodySmall) }
      Text("${readings?.validTime?.let { "Valid $it (${readings.timeZone ?: "local time"})" } ?: "Timestamp unavailable"} · U.S. Air Quality Index · Open-Meteo / CAMS", color = t.muted, style = MaterialTheme.typography.labelSmall)
    }
    val uv = snapshot?.uv
    Column(Modifier.fillMaxWidth().card(t).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Text("UV index · Open-Meteo", color = t.ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
      Text(uv?.value?.let { "${displayValue(it)} · ${uv.validTime ?: "time unavailable"} (${readings?.timeZone ?: "local time"})" } ?: featureLabel(uv?.freshness, loading), color = t.ink, style = MaterialTheme.typography.bodyMedium)
    }
    val precip = snapshot?.precipitation
    Column(Modifier.fillMaxWidth().card(t).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Text("Next 60 minutes · Open-Meteo", color = t.ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
      Text("Times: ${precip?.timeZone ?: "location local time"}", color = t.muted, style = MaterialTheme.typography.labelSmall)
      if (precip?.points.isNullOrEmpty()) Text(featureLabel(precip?.freshness, loading), color = t.muted, style = MaterialTheme.typography.bodySmall)
      else precip!!.points.take(4).forEach { point -> Text("${point.time} · ${displayValue(point.amount)} ${precip.unit ?: ""}", color = t.ink, style = MaterialTheme.typography.bodySmall) }
    }
  }
}

private fun featureLabel(freshness: FeatureFreshness?, loading: Boolean): String = when (freshness) {
  FeatureFreshness.FRESH -> "Current data"
  FeatureFreshness.STALE -> "Cached data · may be out of date"
  FeatureFreshness.UNAVAILABLE -> "Unavailable · no current reading"
  null -> if (loading) "Loading…" else "Unavailable · no current reading"
}

private fun displayValue(value: Double): String = String.format(java.util.Locale.US, "%.1f", value)

@Composable private fun AlertsSection(state: ForecastUiState, context: android.content.Context, t: WeatherTokens) {
  val snapshot = state.alerts
  if (snapshot == null) {
    Text(if (state.alertsLoading) "Checking live weather alerts…" else "Live alert status unavailable. No all-clear can be confirmed.", color = t.muted, modifier = Modifier.card(t).padding(16.dp))
    return
  }
  Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text("Active weather alerts", color = t.ink, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    if (snapshot.isPartial) Text("Some alert details could not be verified. This response may omit additional active alerts.", color = t.muted, modifier = Modifier.card(t).padding(16.dp))
    when {
      snapshot.unavailable -> Text("Live alert status unavailable. No all-clear can be confirmed; forecast data is separate.", color = t.muted, modifier = Modifier.card(t).padding(16.dp))
      snapshot.alerts.isEmpty() -> Text(when {
        snapshot.isStale -> "Live alert status unavailable. Cached data showed no active alerts as of ${snapshot.fetchedAtIso?.let(::formatTimestamp) ?: "unknown"}; this is not a current all-clear."
        snapshot.isPartial -> "No alerts could be confirmed, but this response was incomplete. Do not treat this as an all-clear."
        else -> "No active alerts · checked ${snapshot.fetchedAtIso?.let(::formatTimestamp) ?: "recently"}"
      }, color = t.muted, modifier = Modifier.card(t).padding(16.dp))
      else -> snapshot.alerts.sortedBy { severityRank(it.severity) }.forEach { alert ->
        Column(Modifier.fillMaxWidth().card(t, t.nightSurface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(alert.severity?.let { "$it alert" } ?: "Weather alert", color = t.accent, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
          Text(alert.headline ?: "NWS alert", color = t.ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
          alert.description?.takeIf { it.isNotBlank() }?.let { Text(it, color = t.ink, style = MaterialTheme.typography.bodyMedium) }
          alert.effective?.let { Text("Effective: ${formatTimestamp(it)}", color = t.muted, style = MaterialTheme.typography.bodySmall) }
          if (alert.expiryVerified) alert.expires?.let { Text("Expires: ${formatTimestamp(it)}", color = t.muted, style = MaterialTheme.typography.bodySmall) }
          else Text(alert.expires?.let { "Expiration could not be verified: $it · status uncertain" } ?: "Expiration is unavailable · status uncertain", color = t.muted, style = MaterialTheme.typography.bodySmall)
          if (!alert.expiryVerified) Text("Do not rely on this alert's expiration time.", color = t.muted, style = MaterialTheme.typography.bodySmall)
          val safeUri = runCatching { java.net.URI(alert.uri ?: "") }.getOrNull()?.takeIf {
            it.scheme == "https" && (it.host == "api.weather.gov" || it.host == "www.weather.gov")
          }
          if (safeUri != null) Button(onClick = {
            runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(safeUri.toString()))) }
          }) { Text("View NWS alert") }
        }
      }
    }
    if (snapshot.isStale && snapshot.alerts.isNotEmpty()) Text("Live refresh failed. Showing cached alerts from ${snapshot.fetchedAtIso?.let(::formatTimestamp) ?: "unknown"}; more recent alerts may exist.", color = t.muted, style = MaterialTheme.typography.bodySmall)
  }
}

@Composable private fun ThemePicker(selected: ThemeMode, t: WeatherTokens, onSelect: (ThemeMode) -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("APPEARANCE", color = t.muted, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      ThemeChoices.forEach { mode ->
        val active = selected == mode
        Surface(onClick = { onSelect(mode) }, shape = RoundedCornerShape(24.dp), color = if (active) t.accent else t.card,
          modifier = Modifier.border(1.dp, if (active) t.accent else t.line, RoundedCornerShape(24.dp))) {
          Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }, color = if (active) contrastText(t.accent, t) else t.ink,
            style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
        }
      }
    }
  }
}

@Composable private fun ForecastPeriods(periods: List<NwsHourlyPeriod>, timeZoneId: String?, gridReadings: List<com.example.weather.data.GridMetricReading>, t: WeatherTokens) {
  val days = remember(periods, timeZoneId) { groupForecastDays(periods, timeZoneId) }
  if (days.isEmpty()) {
    Text("No forecast periods are currently available.", color = t.muted, modifier = Modifier.card(t).padding(16.dp))
    return
  }
  val displayZone = timeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.of("UTC")
  val zoneLabel = timeZoneId?.takeIf { runCatching { ZoneId.of(it) }.isSuccess } ?: "UTC (timezone not reported)"
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text("Days and times: $zoneLabel", color = t.muted, style = MaterialTheme.typography.labelSmall)
    days.forEach { day ->
      var expanded by remember(day.date) { mutableStateOf(false) }
      val temperatures = day.periods.mapNotNull { it.temperature }
      val high = temperatures.maxOrNull()
      val low = temperatures.minOrNull()
      val probabilities = day.periods.mapNotNull { it.precipitationProbability }
      val chance = probabilities.maxOrNull()
      val unit = day.periods.firstNotNullOfOrNull { it.temperatureUnit }.orEmpty()
      val temperatureSummary = if (high != null && low != null) {
        if (high == low) "${high.toInt()}°$unit" else "High ${high.toInt()}°$unit, low ${low.toInt()}°$unit"
      } else "Temperature not reported"
      val precipSummary = chance?.let { "Precipitation chance up to ${it.toInt()}%" } ?: "Precipitation chance not reported"
      Column(Modifier.fillMaxWidth().card(t).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(day.date.format(DateTimeFormatter.ofPattern("EEEE, MMM d")), color = t.ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("$temperatureSummary · $precipSummary", color = t.muted, style = MaterialTheme.typography.bodySmall)
          }
          TextButton(onClick = { expanded = !expanded }, modifier = Modifier.semantics { contentDescription = if (expanded) "Collapse ${day.date}" else "Expand ${day.date}" }) {
            Text(if (expanded) "Hide" else "Details")
          }
        }
        if (expanded) {
          Text("Temperature and precipitation by forecast period", color = t.muted, style = MaterialTheme.typography.labelSmall)
          Row(Modifier.fillMaxWidth().height(88.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom) {
            val validTemps = day.periods.mapNotNull { it.temperature }
            val minTemp = validTemps.minOrNull()
            val maxTemp = validTemps.maxOrNull()
            day.periods.forEach { period ->
              val temp = period.temperature
              val tempHeight = if (temp != null && minTemp != null && maxTemp != null) {
                if (minTemp == maxTemp) 24.dp else (18.0 + 34.0 * (temp - minTemp) / (maxTemp - minTemp)).dp
              } else 0.dp
              val pop = period.precipitationProbability?.coerceIn(0.0, 100.0)
              Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                if (temp != null) Text("${temp.toInt()}°", color = t.ink, style = MaterialTheme.typography.labelSmall)
                Box(Modifier.width(if (temp == null) 1.dp else 8.dp).height(tempHeight).background(if (temp == null) Color.Transparent else t.accent, RoundedCornerShape(4.dp)))
                Spacer(Modifier.height(3.dp))
                Box(Modifier.fillMaxWidth(0.62f).height(if (pop == null) 1.dp else maxOf(2.dp, (pop * 0.22).dp)).background(if (pop == null) t.line else t.accent.copy(alpha = 0.55f), RoundedCornerShape(3.dp)))
                Text(runCatching { java.time.ZonedDateTime.parse(period.startTimeIso).format(DateTimeFormatter.ofPattern("ha")) }.getOrDefault("—"), color = t.muted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
              }
            }
          }
          Text("Blue bars: temperature (reported values only). Lower bars: precipitation probability; blank means not reported.", color = t.muted, style = MaterialTheme.typography.labelSmall)
          day.periods.forEach { period ->
            Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
              val time = runCatching { Instant.parse(period.startTimeIso).atZone(displayZone).format(DateTimeFormatter.ofPattern("h:mm a XXX")) }.getOrDefault(period.startTimeIso)
              val endTime = period.endTimeIso?.let { value -> runCatching { Instant.parse(value).atZone(displayZone).format(DateTimeFormatter.ofPattern("h:mm a XXX")) }.getOrNull() }
              Text(if (endTime == null) time else "$time–$endTime", color = t.ink, style = MaterialTheme.typography.bodySmall)
              Text(period.shortForecast ?: "Forecast description not reported", color = t.ink, style = MaterialTheme.typography.bodySmall)
              val tempText = period.temperature?.let { "${it.toInt()}°${period.temperatureUnit.orEmpty()}" } ?: "Temperature not reported"
              val precipText = period.precipitationProbability?.let { "${it.toInt()}% precipitation chance" } ?: "Precipitation chance not reported"
              val quantitative = period.quantitativePrecipitation?.let { " · ${it} ${period.quantitativePrecipitationUnit ?: ""} precipitation" } ?: ""
              Text("$tempText · $precipText$quantitative", color = t.muted, style = MaterialTheme.typography.labelSmall)
              val wind = listOfNotNull(period.windSpeed, period.windDirection).joinToString(" ")
              if (wind.isNotBlank()) Text("Wind $wind", color = t.muted, style = MaterialTheme.typography.labelSmall)
              val readingsForHour = gridReadings.filter { it.hourStart == runCatching { Instant.parse(period.startTimeIso) }.getOrNull() }
              readingsForHour.forEach { reading ->
                val shown: String = reading.value?.let { value -> displayValue(value) } ?: return@forEach
                val amount = when (reading.metric) {
                  com.example.weather.data.GridMetric.APPARENT_TEMPERATURE -> "$shown ${reading.displayUnit}"
                  com.example.weather.data.GridMetric.WIND_GUST -> "$shown ${reading.displayUnit}"
                  com.example.weather.data.GridMetric.SKY_COVER -> "$shown${reading.displayUnit}"
                  com.example.weather.data.GridMetric.SNOWFALL_AMOUNT, com.example.weather.data.GridMetric.QUANTITATIVE_PRECIPITATION -> "$shown ${reading.displayUnit} / interval"
                }
                Text("${reading.displayLabel} · $amount · NWS grid", color = t.muted, style = MaterialTheme.typography.labelSmall)
              }
              period.detailedForecast?.takeIf { it.isNotBlank() }?.let { Text(it, color = t.ink, style = MaterialTheme.typography.bodySmall) }
            }
          }
        }
      }
    }
  }
}

@Composable private fun LoadingState(t: WeatherTokens) {
  Row(Modifier.fillMaxWidth().card(t).padding(18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
    CircularProgressIndicator(color = t.accent, modifier = Modifier.height(22.dp))
    Text("Loading forecast…", color = t.ink, style = MaterialTheme.typography.bodyMedium)
  }
}

@Composable private fun GridStatus(state: ForecastUiState, t: WeatherTokens) {
  val label = when {
    state.gridLoading -> "Loading optional NWS grid details…"
    state.gridUnavailable -> "NWS grid details unavailable"
    state.snapshot?.gridForecast != null -> null
    else -> null
  }
  label?.let { Text(it, color = t.muted, style = MaterialTheme.typography.labelSmall) }
}

@Composable private fun SnapshotStatus(state: ForecastUiState, t: WeatherTokens) {
  val snapshot = state.snapshot ?: return
  val status = if (snapshot.source == WeatherDataSource.CACHE || snapshot.isStale) "Cached forecast · may be stale" else "Updated ${formatTimestamp(snapshot.fetchedAtIso)}"
  Text(status, color = t.muted, style = MaterialTheme.typography.bodySmall)
}

@Composable private fun RefreshButton(state: ForecastUiState, onRefresh: () -> Unit, t: WeatherTokens) {
  Button(onClick = onRefresh, enabled = !state.isRefreshing, colors = ButtonDefaults.buttonColors(containerColor = t.accent, contentColor = contrastText(t.accent, t)),
    shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
    if (state.isRefreshing) CircularProgressIndicator(color = contrastText(t.accent, t), modifier = Modifier.height(20.dp)) else Text("Refresh forecast", fontWeight = FontWeight.SemiBold)
  }
}

@Composable private fun SyncControls(syncSettings: com.example.weather.sync.SyncPolicy.SyncSettings, context: android.content.Context, onChange: (com.example.weather.sync.SyncPolicy.SyncSettings) -> Unit) {
  val t = LocalWeatherTokens.current
  Column(Modifier.card(t).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text("BACKGROUND UPDATES", color = t.muted, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
      Button(onClick = {
        val updated = SyncSettingsStore.save(context, syncSettings.copy(enabled = !syncSettings.enabled)); onChange(updated); WeatherWidgetProvider.refresh(context)
      }, colors = ButtonDefaults.buttonColors(containerColor = t.nightSurface, contentColor = t.ink)) { Text(if (syncSettings.enabled) "Sync on" else "Sync off") }
      Button(onClick = {
        val options = SyncPolicy.SUPPORTED_INTERVALS_MINUTES
        val next = options[(options.indexOf(syncSettings.intervalMinutes).coerceAtLeast(0) + 1) % options.size]
        onChange(SyncSettingsStore.save(context, syncSettings.copy(intervalMinutes = next)))
      }, enabled = syncSettings.enabled, colors = ButtonDefaults.buttonColors(containerColor = t.nightSurface, contentColor = t.ink)) { Text("Every ${syncSettings.intervalMinutes} min") }
    }
  }
}

private fun Modifier.card(t: WeatherTokens, color: Color = t.card): Modifier = this.background(color, RoundedCornerShape(18.dp))
  .then(if (t.bg == Color(0xFF000000)) Modifier.border(1.dp, t.oledBorder, RoundedCornerShape(18.dp)) else Modifier)

private fun contrastText(background: Color, t: WeatherTokens): Color = if (background == t.accent && (t.bg != Color(0xFFEEF3F9))) Color(0xFF14233A) else Color.White

private fun severityRank(value: String?): Int = when (value?.lowercase()) {
  "extreme" -> 0
  "severe" -> 1
  "moderate" -> 2
  "minor" -> 3
  "unknown" -> 4
  else -> 5
}

private fun formatTimestamp(value: String): String = try {
  DateTimeFormatter.ofPattern("EEE, h a").withZone(ZoneId.systemDefault()).format(Instant.parse(value))
} catch (_: Exception) { value }

@Preview(showBackground = true, showSystemUi = true)
@Composable fun MainScreenPreview() { WeatherTheme { MainScreen() } }
