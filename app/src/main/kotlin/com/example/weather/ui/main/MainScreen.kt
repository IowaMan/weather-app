package com.example.weather.ui.main

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.example.weather.R
import com.example.weather.data.AirQualityFeature
import com.example.weather.data.AlertsSnapshot
import com.example.weather.data.FeatureFreshness
import com.example.weather.data.ForecastGridSnapshot
import com.example.weather.data.ForegroundLocationResolver
import com.example.weather.data.GeoLocation
import com.example.weather.data.GridMetric
import com.example.weather.data.GridMetricReading
import com.example.weather.data.LocationTimeoutException
import com.example.weather.data.NwsAlertsRepository
import com.example.weather.data.NwsForecastDay
import com.example.weather.data.NwsHourlyPeriod
import com.example.weather.data.NwsObservationRepository
import com.example.weather.data.NwsStationObservation
import com.example.weather.data.NwsWeatherRepository
import com.example.weather.data.ObservationSnapshot
import com.example.weather.data.OpenMeteoPlaceSearchRepository
import com.example.weather.data.OpenMeteoRepository
import com.example.weather.data.OpenMeteoSnapshot
import com.example.weather.data.PersistentAlertsCache
import com.example.weather.data.PersistentOpenMeteoCache
import com.example.weather.data.PersistentWeatherCache
import com.example.weather.data.PollutantReadings
import com.example.weather.data.PrecipitationFeature
import com.example.weather.data.PrecipitationPoint
import com.example.weather.data.SelectedPlaceStore
import com.example.weather.data.UrlConnectionNwsHttpTransport
import com.example.weather.data.UvFeature
import com.example.weather.data.WeatherDataSource
import com.example.weather.data.WeatherSnapshot
import com.example.weather.data.currentPeriod
import com.example.weather.data.groupForecastDays
import com.example.weather.sync.PrecipitationAlertStore
import com.example.weather.sync.PrecipitationNotifier
import com.example.weather.sync.SyncPolicy
import com.example.weather.sync.SyncSettingsStore
import com.example.weather.ui.theme.LocalWeatherTokens
import com.example.weather.ui.theme.SkyCondition
import com.example.weather.ui.theme.TempUnit
import com.example.weather.ui.theme.ThemeMode
import com.example.weather.ui.theme.ThemePreferenceStore
import com.example.weather.ui.theme.WeatherIconState
import com.example.weather.ui.theme.WeatherTheme
import com.example.weather.ui.theme.WeatherTokens
import com.example.weather.ui.theme.isPeriodDaytime
import com.example.weather.ui.theme.skyConditionForForecast
import com.example.weather.ui.theme.weatherIconColorFilter
import com.example.weather.ui.theme.weatherIconStateForForecast
import com.example.weather.ui.theme.weatherTokens
import com.example.weather.widget.WeatherWidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

private val ThemeChoices = listOf(ThemeMode.OLED, ThemeMode.WEATHER, ThemeMode.DARK, ThemeMode.LIGHT, ThemeMode.SYSTEM)

// Pre-allocated formatters (zero per-frame / per-recomposition allocation)
private val DAY_ROW_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
private val HOUR_LABEL_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("ha", Locale.US)
private val ALERT_TIME_FMT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE, h:mm a", Locale.US).withZone(ZoneId.systemDefault())

@Composable
fun MainScreen(
    onItemClick: (NavKey) -> Unit = {},
    modifier: Modifier = Modifier,
    injectedViewModel: MainScreenViewModel? = null,
) {
    val context = LocalContext.current
    val repository = remember(context) {
        NwsWeatherRepository(
            UrlConnectionNwsHttpTransport(),
            PersistentWeatherCache(File(context.filesDir, "weather_cache.json"))
        )
    }
    val openMeteoRepository = remember(context) {
        OpenMeteoRepository(
            cache = PersistentOpenMeteoCache(File(context.filesDir, "open_meteo_cache.json"))
        )
    }
    val observationRepository = remember { NwsObservationRepository(UrlConnectionNwsHttpTransport()) }
    val alertsRepository = remember(context) {
        NwsAlertsRepository(
            UrlConnectionNwsHttpTransport(),
            PersistentAlertsCache(File(context.filesDir, "alerts_cache.json"))
        )
    }
    val actualViewModel: MainScreenViewModel = injectedViewModel ?: viewModel {
        MainScreenViewModel(
            repository = repository,
            location = SelectedPlaceStore.selected(context),
            onFreshWeather = { WeatherWidgetProvider.refresh(context) },
            alertsRepository = alertsRepository,
            placeSearchRepository = OpenMeteoPlaceSearchRepository(),
            openMeteoRepository = openMeteoRepository,
            observationRepository = observationRepository
        )
    }
    val state by actualViewModel.uiState.collectAsStateWithLifecycle()
    var syncSettings by remember(context) { mutableStateOf(SyncSettingsStore.read(context)) }
    var precipAlertsEnabled by remember(context) { mutableStateOf(PrecipitationAlertStore.isEnabled(context)) }
    var selectedMode by remember(context) { mutableStateOf(ThemePreferenceStore.read(context)) }
    var tempUnit by remember(context) { mutableStateOf(ThemePreferenceStore.readTempUnit(context)) }
    var locationDialog by remember { mutableStateOf(false) }
    var settingsDialog by remember { mutableStateOf(false) }
    var widgetDialog by remember { mutableStateOf(false) }

    ForecastScreenContent(
        state = state,
        selectedMode = selectedMode,
        tempUnit = tempUnit,
        syncSettings = syncSettings,
        onRefresh = actualViewModel::refresh,
        onOpenLocation = { locationDialog = true },
        onOpenSettings = { settingsDialog = true },
        onOpenWidgetStudio = { widgetDialog = true },
        onOpenAlertUri = { uri ->
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) }
        },
        modifier = modifier
    )

    if (locationDialog) {
        LocationPickerDialog(
            state = state,
            viewModel = actualViewModel,
            context = context,
            onDismiss = { locationDialog = false }
        )
    }

    if (settingsDialog) {
        SettingsDialog(
            selectedMode = selectedMode,
            tempUnit = tempUnit,
            syncSettings = syncSettings,
            precipAlertsEnabled = precipAlertsEnabled,
            locationName = state.location.name,
            context = context,
            onSelectMode = { mode ->
                selectedMode = mode
                ThemePreferenceStore.save(context, mode)
                WeatherWidgetProvider.refresh(context)
            },
            onSelectTempUnit = { unit ->
                tempUnit = unit
                ThemePreferenceStore.saveTempUnit(context, unit)
                WeatherWidgetProvider.refresh(context)
            },
            onUpdateSync = { updated ->
                val saved = SyncSettingsStore.save(context, updated)
                syncSettings = saved
                WeatherWidgetProvider.refresh(context)
            },
            onTogglePrecipAlerts = { enabled ->
                precipAlertsEnabled = enabled
                PrecipitationAlertStore.setEnabled(context, enabled)
                if (enabled) {
                    PrecipitationNotifier.ensureChannel(context)
                    if (!syncSettings.enabled) {
                        val autoInterval = if (syncSettings.intervalMinutes > 30) 30 else syncSettings.intervalMinutes
                        val saved = SyncSettingsStore.save(
                            context,
                            syncSettings.copy(enabled = true, intervalMinutes = autoInterval)
                        )
                        syncSettings = saved
                    }
                }
            },
            onOpenWidgetStudio = {
                settingsDialog = false
                widgetDialog = true
            },
            onDismiss = { settingsDialog = false }
        )
    }

    if (widgetDialog) {
        WidgetStudioDialog(
            state = state,
            selectedMode = selectedMode,
            tempUnit = tempUnit,
            context = context,
            onDismiss = { widgetDialog = false }
        )
    }
}

@Composable
internal fun ForecastScreenContent(
    state: ForecastUiState,
    selectedMode: ThemeMode,
    tempUnit: TempUnit,
    syncSettings: SyncPolicy.SyncSettings,
    onRefresh: () -> Unit,
    onOpenLocation: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenWidgetStudio: () -> Unit,
    onOpenAlertUri: (String) -> Unit,
    modifier: Modifier = Modifier,
    initialAqiExpanded: Boolean = false,
    autoLoadRadar: Boolean = true
) {
    val darkSystem = isSystemInDarkTheme()
    val periods = state.snapshot?.periods.orEmpty()
    val zone = remember(state.snapshot?.timeZoneId) {
        state.snapshot?.timeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()
    }
    val referenceNow = remember(state.snapshot?.fetchedAtIso) { Instant.now() }
    val current = remember(periods, referenceNow) {
        currentPeriod(periods, referenceNow) ?: periods.firstOrNull()
    }
    val sky = remember(current?.shortForecast) { skyConditionForForecast(current?.shortForecast) }
    val tokens = remember(selectedMode, darkSystem, sky) { weatherTokens(selectedMode, darkSystem, sky) }
    val groupedDays = remember(periods, state.snapshot?.timeZoneId) {
        groupForecastDays(periods, state.snapshot?.timeZoneId)
    }
    val nextHours = remember(periods, referenceNow) {
        WeatherWidgetProvider.selectNextHours(periods, referenceNow, 6)
    }
    val radarController = rememberAutoLoadingRadarController(state.location, autoLoad = autoLoadRadar)

    var isAqiExpanded by rememberSaveable { mutableStateOf(initialAqiExpanded) }
    var expandedDayIso by rememberSaveable { mutableStateOf<String?>(null) }

    CompositionLocalProvider(LocalWeatherTokens provides tokens) {
        val t = LocalWeatherTokens.current
        Surface(modifier = modifier.fillMaxSize(), color = t.bg) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(t.bg)
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                val isWide = maxWidth >= 840.dp
                if (isWide) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 28.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        LazyColumn(
                            modifier = Modifier.weight(0.45f).fillMaxSize(),
                            contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            primarySummaryItems(
                                state = state,
                                current = current,
                                groupedDays = groupedDays,
                                nextHours = nextHours,
                                zone = zone,
                                tempUnit = tempUnit,
                                syncSettings = syncSettings,
                                isAqiExpanded = isAqiExpanded,
                                onToggleAqi = { isAqiExpanded = !isAqiExpanded },
                                onRefresh = onRefresh,
                                onOpenLocation = onOpenLocation,
                                onOpenSettings = onOpenSettings,
                                onOpenWidgetStudio = onOpenWidgetStudio,
                                onOpenAlertUri = onOpenAlertUri,
                                t = t
                            )
                        }
                        LazyColumn(
                            modifier = Modifier.weight(0.55f).fillMaxSize(),
                            contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            dailyAndRadarItems(
                                state = state,
                                groupedDays = groupedDays,
                                zone = zone,
                                tempUnit = tempUnit,
                                expandedDayIso = expandedDayIso,
                                onToggleDay = { iso -> expandedDayIso = if (expandedDayIso == iso) null else iso },
                                radarController = radarController,
                                onOpenWidgetStudio = onOpenWidgetStudio,
                                t = t
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        primarySummaryItems(
                            state = state,
                            current = current,
                            groupedDays = groupedDays,
                            nextHours = nextHours,
                            zone = zone,
                            tempUnit = tempUnit,
                            syncSettings = syncSettings,
                            isAqiExpanded = isAqiExpanded,
                            onToggleAqi = { isAqiExpanded = !isAqiExpanded },
                            onRefresh = onRefresh,
                            onOpenLocation = onOpenLocation,
                            onOpenSettings = onOpenSettings,
                            onOpenWidgetStudio = onOpenWidgetStudio,
                            onOpenAlertUri = onOpenAlertUri,
                            t = t
                        )
                        dailyAndRadarItems(
                            state = state,
                            groupedDays = groupedDays,
                            zone = zone,
                            tempUnit = tempUnit,
                            expandedDayIso = expandedDayIso,
                            onToggleDay = { iso -> expandedDayIso = if (expandedDayIso == iso) null else iso },
                            radarController = radarController,
                            onOpenWidgetStudio = onOpenWidgetStudio,
                            t = t
                        )
                    }
                }
            }
        }
    }
}

private fun LazyListScope.primarySummaryItems(
    state: ForecastUiState,
    current: NwsHourlyPeriod?,
    groupedDays: List<NwsForecastDay>,
    nextHours: List<NwsHourlyPeriod>,
    zone: ZoneId,
    tempUnit: TempUnit,
    syncSettings: SyncPolicy.SyncSettings,
    isAqiExpanded: Boolean,
    onToggleAqi: () -> Unit,
    onRefresh: () -> Unit,
    onOpenLocation: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenWidgetStudio: () -> Unit,
    onOpenAlertUri: (String) -> Unit,
    t: WeatherTokens
) {
    item(key = "top_bar", contentType = "top_bar") {
        TopAppHeader(
            location = state.location,
            isRefreshing = state.isRefreshing,
            onLocationClick = onOpenLocation,
            onWidgetClick = onOpenWidgetStudio,
            onRefreshClick = onRefresh,
            onSettingsClick = onOpenSettings,
            t = t
        )
    }

    item(key = "hero", contentType = "hero") {
        HeroSection(
            state = state,
            current = current,
            today = groupedDays.firstOrNull(),
            zone = zone,
            tempUnit = tempUnit,
            syncSettings = syncSettings,
            isAqiExpanded = isAqiExpanded,
            onToggleAqi = onToggleAqi,
            t = t
        )
    }

    val aqiReadings = state.openMeteo?.airQuality?.readings
    if (aqiReadings?.usAqi != null && isAqiExpanded) {
        item(key = "aqi_breakdown", contentType = "aqi_breakdown") {
            AqiBreakdownCard(
                readings = aqiReadings,
                uvValue = state.openMeteo.uv.value,
                t = t,
                onDismiss = onToggleAqi
            )
        }
    }

    if (state.isLoading && state.snapshot == null) {
        item(key = "loading_card", contentType = "status_card") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .freedomCard(t = t, backgroundColor = t.card, cornerRadiusDp = 18)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(color = t.accent, modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                Text("Loading live forecast…", color = t.ink, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    state.errorMessage?.let { error ->
        item(key = "error_banner", contentType = "status_card") {
            Text(
                text = error,
                color = t.warm,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .fillMaxWidth()
                    .freedomCard(t = t, backgroundColor = t.card, cornerRadiusDp = 16, borderColor = t.warm.copy(alpha = 0.45f))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }

    if (nextHours.isNotEmpty()) {
        item(key = "hourly_strip", contentType = "hourly_strip") {
            HourlyGlanceStripCard(
                hours = nextHours,
                zone = zone,
                tempUnit = tempUnit,
                t = t
            )
        }
    }

    item(key = "alerts", contentType = "alerts") {
        CompactAlertsSection(
            alerts = state.alerts,
            alertsLoading = state.alertsLoading,
            onOpenAlertUri = onOpenAlertUri,
            t = t
        )
    }

    item(key = "conditions_bento", contentType = "conditions_bento") {
        ConditionsBentoGrid(
            observation = state.observation,
            observationLoading = state.observationLoading,
            openMeteo = state.openMeteo,
            openMeteoLoading = state.openMeteoLoading,
            tempUnit = tempUnit,
            t = t
        )
    }
}

private fun LazyListScope.dailyAndRadarItems(
    state: ForecastUiState,
    groupedDays: List<NwsForecastDay>,
    zone: ZoneId,
    tempUnit: TempUnit,
    expandedDayIso: String?,
    onToggleDay: (String) -> Unit,
    radarController: RadarUiController,
    onOpenWidgetStudio: () -> Unit,
    t: WeatherTokens
) {
    if (groupedDays.isNotEmpty()) {
        item(key = "daily_section_header", contentType = "section_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, start = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "DAILY FORECAST",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                    color = t.muted
                )
                Text(
                    text = "Tap a day for hourly",
                    fontSize = 11.sp,
                    color = t.muted
                )
            }
        }

        val today = LocalDate.now(zone)
        val gridReadings = state.snapshot?.gridForecast?.readings.orEmpty()

        groupedDays.forEach { day ->
            val iso = day.date.toString()
            val isExpanded = expandedDayIso == iso
            val dayLabel = when (day.date) {
                today -> "Today"
                today.plusDays(1) -> "Tomorrow"
                else -> day.date.format(DAY_ROW_FMT)
            }

            item(key = "day_$iso", contentType = "daily_row") {
                DailyForecastRowCard(
                    dayLabel = dayLabel,
                    day = day,
                    tempUnit = tempUnit,
                    isExpanded = isExpanded,
                    onClick = { onToggleDay(iso) },
                    t = t
                )
            }

            if (isExpanded) {
                items(
                    items = day.periods,
                    key = { period -> "hour_${iso}_${period.startTimeIso}" },
                    contentType = { "hourly_row" }
                ) { period ->
                    HourlyForecastDetailRow(
                        period = period,
                        zone = zone,
                        tempUnit = tempUnit,
                        gridReadings = gridReadings,
                        t = t
                    )
                }
            }
        }
    } else if (!state.isLoading) {
        item(key = "no_periods", contentType = "status_card") {
            Text(
                text = "No forecast periods are currently available.",
                color = t.muted,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .fillMaxWidth()
                    .freedomCard(t = t, backgroundColor = t.card, cornerRadiusDp = 18)
                    .padding(16.dp)
            )
        }
    }

    item(key = "radar_section", contentType = "radar") {
        RadarSection(radarController, t)
    }

    item(key = "widget_promo_row", contentType = "widget_promo") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .freedomCard(t = t, backgroundColor = t.elevated, cornerRadiusDp = 18, borderColor = t.accent.copy(alpha = 0.4f))
                .clickable(onClick = onOpenWidgetStudio)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(t.accent.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_widgets),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(t.accent),
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Home Screen Widget",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.ink
                )
                Text(
                    text = "Sky-gradient 4-day forecast with day & night icons",
                    fontSize = 12.sp,
                    color = t.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "Preview ›",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.accent
            )
        }
    }

    item(key = "attribution_footer", contentType = "footer") {
        val statusText = state.snapshot?.let { snap ->
            val freshness = if (snap.source == WeatherDataSource.CACHE || snap.isStale) "Cached" else "Live"
            "$freshness · National Weather Service & Open-Meteo"
        } ?: "National Weather Service & Open-Meteo"
        Text(
            text = statusText,
            fontSize = 11.sp,
            color = t.muted,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun TopAppHeader(
    location: GeoLocation,
    isRefreshing: Boolean,
    onLocationClick: () -> Unit,
    onWidgetClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onSettingsClick: () -> Unit,
    t: WeatherTokens
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = stringResource(R.string.app_name).uppercase(Locale.US),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                color = t.accent,
                maxLines = 1
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onLocationClick)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_location),
                    contentDescription = "Change location",
                    colorFilter = ColorFilter.tint(t.muted),
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = location.name ?: "Des Moines, IA",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "▾",
                    fontSize = 12.sp,
                    color = t.muted
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            HeaderCircleButton(
                iconRes = R.drawable.ic_widgets,
                contentDesc = "Home screen widget",
                onClick = onWidgetClick,
                t = t
            )
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(t.elevated, CircleShape)
                    .border(1.dp, t.line, CircleShape)
                    .clickable(enabled = !isRefreshing, onClick = onRefreshClick)
                    .semantics { contentDescription = "Refresh forecast" },
                contentAlignment = Alignment.Center
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(color = t.accent, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Image(
                        painter = painterResource(R.drawable.ic_refresh),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(t.ink),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            HeaderCircleButton(
                iconRes = R.drawable.ic_settings,
                contentDesc = "Settings",
                onClick = onSettingsClick,
                t = t
            )
        }
    }
}

@Composable
private fun HeaderCircleButton(
    iconRes: Int,
    contentDesc: String,
    onClick: () -> Unit,
    t: WeatherTokens
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(t.elevated, CircleShape)
            .border(1.dp, t.line, CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = contentDesc },
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = null,
            colorFilter = ColorFilter.tint(t.ink),
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun HeroSection(
    state: ForecastUiState,
    current: NwsHourlyPeriod?,
    today: NwsForecastDay?,
    zone: ZoneId,
    tempUnit: TempUnit,
    syncSettings: SyncPolicy.SyncSettings,
    isAqiExpanded: Boolean,
    onToggleAqi: () -> Unit,
    t: WeatherTokens
) {
    val isDaytime = current?.let { isPeriodDaytime(it, zone) } ?: true
    val iconState = weatherIconStateForForecast(current?.shortForecast, isDaytime)
    val usAqi = state.openMeteo?.airQuality?.readings?.usAqi?.roundToInt()

    val hero = remember(
        state.snapshot,
        state.observation,
        state.openMeteo,
        state.isLoading,
        state.isRefreshing,
        current,
        today,
        zone,
        tempUnit,
        syncSettings
    ) {
        buildHeroSummary(
            state = state,
            current = current,
            today = today,
            zone = zone,
            tempUnit = tempUnit,
            syncSettings = syncSettings
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (current != null || state.observation?.observation?.temperatureC != null) {
                Image(
                    painter = painterResource(iconState.iconRes),
                    contentDescription = iconState.label,
                    colorFilter = weatherIconColorFilter(iconState, t.isLight),
                    modifier = Modifier.size(46.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = hero.temperatureText,
                    fontSize = 54.sp,
                    lineHeight = 56.sp,
                    fontWeight = FontWeight.Bold,
                    color = t.ink,
                    maxLines = 1
                )
                if (usAqi != null) {
                    Spacer(modifier = Modifier.width(14.dp))
                    AqiCircleBadge(
                        usAqi = usAqi,
                        isExpanded = isAqiExpanded,
                        t = t,
                        onClick = onToggleAqi
                    )
                }
            } else {
                Text(
                    text = hero.temperatureText,
                    fontSize = 52.sp,
                    fontWeight = FontWeight.Bold,
                    color = t.muted
                )
            }
        }

        Text(
            text = hero.conditionText,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = t.ink,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        if (hero.feelsLikeText != null || hero.highLowText != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                hero.feelsLikeText?.let { feels ->
                    Text(
                        text = feels,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = t.ink
                    )
                }
                if (hero.feelsLikeText != null && hero.highLowText != null) {
                    Text(
                        text = "  ·  ",
                        fontSize = 14.sp,
                        color = t.muted
                    )
                }
                hero.highLowText?.let { hl ->
                    Text(
                        text = hl,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = t.muted
                    )
                }
            }
        }

        hero.metadataLine?.let { meta ->
            Text(
                text = meta,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = t.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }

        hero.sourceCaption?.let { caption ->
            Text(
                text = caption,
                fontSize = 11.sp,
                color = t.muted.copy(alpha = 0.85f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactAlertsSection(
    alerts: AlertsSnapshot?,
    alertsLoading: Boolean,
    onOpenAlertUri: (String) -> Unit,
    t: WeatherTokens
) {
    if (alerts == null) {
        if (alertsLoading) {
            Text(
                text = "Checking NWS alerts…",
                fontSize = 12.sp,
                color = t.muted,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
        return
    }

    if (alerts.alerts.isEmpty()) {
        val statusMsg = when {
            alerts.unavailable -> "NWS alert status unavailable"
            alerts.isStale -> "Cached alert check · live status unavailable"
            alerts.isPartial -> "Alert check incomplete · verify with NWS"
            else -> "No active NWS alerts"
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .freedomCard(t = t, backgroundColor = t.card, cornerRadiusDp = 14)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(
                        if (!alerts.unavailable && !alerts.isStale && !alerts.isPartial) Color(0xFF66BB6A)
                        else t.muted,
                        CircleShape
                    )
            )
            Text(
                text = statusMsg,
                fontSize = 12.sp,
                color = t.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "ACTIVE NWS ALERTS",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            color = t.warm,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        alerts.alerts.sortedBy { severityRank(it.severity) }.forEach { alert ->
            var showDetails by remember(alert.id) { mutableStateOf(false) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .freedomCard(
                        t = t,
                        backgroundColor = t.elevated,
                        cornerRadiusDp = 18,
                        borderColor = t.warm.copy(alpha = 0.65f)
                    )
                    .clickable { showDetails = !showDetails }
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = (alert.severity?.uppercase(Locale.US) ?: "WEATHER") + " ALERT",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp,
                        color = t.warm
                    )
                    Text(
                        text = if (showDetails) "Hide ▲" else "Details ▼",
                        fontSize = 11.sp,
                        color = t.muted
                    )
                }
                Text(
                    text = alert.headline ?: "NWS Alert",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.ink
                )
                if (alert.expiryVerified && alert.expires != null) {
                    Text(
                        text = "Until ${formatAlertTimestamp(alert.expires)}",
                        fontSize = 12.sp,
                        color = t.muted
                    )
                }
                if (showDetails) {
                    alert.description?.takeIf { it.isNotBlank() }?.let {
                        Text(text = it, fontSize = 12.sp, color = t.ink)
                    }
                    val safeUri = runCatching { URI(alert.uri ?: "") }.getOrNull()?.takeIf {
                        it.scheme == "https" && (it.host == "api.weather.gov" || it.host == "www.weather.gov")
                    }
                    if (safeUri != null) {
                        Button(
                            onClick = { onOpenAlertUri(safeUri.toString()) },
                            colors = ButtonDefaults.buttonColors(containerColor = t.accent, contentColor = Color(0xFF0A1220)),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Open official NWS alert", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DailyForecastRowCard(
    dayLabel: String,
    day: NwsForecastDay,
    tempUnit: TempUnit,
    isExpanded: Boolean,
    onClick: () -> Unit,
    t: WeatherTokens
) {
    val temperatures = remember(day) { day.periods.mapNotNull { it.temperature } }
    val rawUnit = remember(day) { day.periods.firstNotNullOfOrNull { it.temperatureUnit } ?: "F" }
    val high = temperatures.maxOrNull()
    val low = temperatures.minOrNull()
    val maxPrecip = remember(day) {
        day.periods.mapNotNull { it.precipitationProbability }.maxOrNull()?.roundToInt() ?: 0
    }
    val repForecast = remember(day) {
        day.periods.getOrNull(day.periods.size / 2)?.shortForecast ?: day.periods.firstOrNull()?.shortForecast
    }
    val iconState = remember(repForecast) { weatherIconStateForForecast(repForecast, isDaytime = true) }

    val borderColor = if (isExpanded) t.accent.copy(alpha = 0.75f)
    else if (t.bg == Color(0xFF000000)) t.oledBorder else t.line

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .freedomCard(
                t = t,
                backgroundColor = if (isExpanded) t.elevated else t.card,
                cornerRadiusDp = 18,
                borderColor = borderColor
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = if (isExpanded) "Collapse $dayLabel" else "Expand $dayLabel" }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = dayLabel,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = t.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (isExpanded) "Hide hourly ▲" else "Hourly forecast ▼",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = t.accent,
                    maxLines = 1
                )
                if (maxPrecip >= 15) {
                    Text(
                        text = "$maxPrecip% rain",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = t.rain,
                        maxLines = 1
                    )
                }
            }
        }

        Image(
            painter = painterResource(iconState.iconRes),
            contentDescription = iconState.label,
            colorFilter = weatherIconColorFilter(iconState, t.isLight),
            modifier = Modifier.size(24.dp)
        )

        Spacer(modifier = Modifier.width(12.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = high?.let { tempUnit.formatShort(it, rawUnit) } ?: "—",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = t.ink,
                maxLines = 1
            )
            Text(
                text = " / ${low?.let { tempUnit.formatShort(it, rawUnit) } ?: "—"}",
                fontSize = 14.sp,
                color = t.muted,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun HourlyForecastDetailRow(
    period: NwsHourlyPeriod,
    zone: ZoneId,
    tempUnit: TempUnit,
    gridReadings: List<GridMetricReading>,
    t: WeatherTokens
) {
    val hourLabel = remember(period.startTimeIso, zone) {
        runCatching {
            Instant.parse(period.startTimeIso).atZone(zone)
                .format(HOUR_LABEL_FMT).lowercase(Locale.US)
        }.getOrDefault("—")
    }
    val iconState = remember(period.shortForecast, period.startTimeIso, zone) {
        weatherIconStateForForecast(period.shortForecast, isPeriodDaytime(period, zone))
    }
    val precip = period.precipitationProbability?.roundToInt() ?: 0
    val wind = remember(period.windSpeed, period.windDirection) {
        listOfNotNull(period.windSpeed, period.windDirection).joinToString(" ")
    }
    val feelsLike = remember(period.startTimeIso, gridReadings) {
        val instant = runCatching { Instant.parse(period.startTimeIso) }.getOrNull() ?: return@remember null
        gridReadings.firstOrNull { it.hourStart == instant && it.metric == GridMetric.APPARENT_TEMPERATURE }?.value
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .freedomCard(t = t, backgroundColor = t.elevated, cornerRadiusDp = 14)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = hourLabel,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = t.ink,
            maxLines = 1,
            modifier = Modifier.width(48.dp)
        )
        Image(
            painter = painterResource(iconState.iconRes),
            contentDescription = iconState.label,
            colorFilter = weatherIconColorFilter(iconState, t.isLight),
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = period.shortForecast ?: iconState.shortLabel,
                fontSize = 12.sp,
                color = t.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = buildString {
                if (wind.isNotBlank()) append("Wind $wind")
                if (feelsLike != null) {
                    if (isNotEmpty()) append(" · ")
                    append("Feels ${tempUnit.formatFromCelsius(feelsLike)}")
                }
            }
            if (meta.isNotEmpty()) {
                Text(
                    text = meta,
                    fontSize = 10.sp,
                    color = t.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (precip >= 15) {
            Text(
                text = "$precip%",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = t.rain,
                maxLines = 1,
                modifier = Modifier.padding(end = 10.dp)
            )
        }
        Text(
            text = period.temperature?.let { tempUnit.formatShort(it, period.temperatureUnit) } ?: "—",
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = t.ink,
            maxLines = 1
        )
    }
}

@Composable
private fun SettingsDialog(
    selectedMode: ThemeMode,
    tempUnit: TempUnit,
    syncSettings: SyncPolicy.SyncSettings,
    precipAlertsEnabled: Boolean,
    locationName: String?,
    context: Context,
    onSelectMode: (ThemeMode) -> Unit,
    onSelectTempUnit: (TempUnit) -> Unit,
    onUpdateSync: (SyncPolicy.SyncSettings) -> Unit,
    onTogglePrecipAlerts: (Boolean) -> Unit,
    onOpenWidgetStudio: () -> Unit,
    onDismiss: () -> Unit
) {
    var notifMessage by remember { mutableStateOf<String?>(null) }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onTogglePrecipAlerts(true)
            notifMessage = "Next-hour precipitation alerts enabled."
        } else {
            onTogglePrecipAlerts(false)
            notifMessage = "Notification permission denied. Enable it in Android app settings to get rain alerts."
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("APPEARANCE", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ThemeChoices.forEach { mode ->
                            val active = selectedMode == mode
                            Surface(
                                onClick = { onSelectMode(mode) },
                                shape = RoundedCornerShape(999.dp),
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = when (mode) {
                                        ThemeMode.OLED -> "AMOLED"
                                        ThemeMode.WEATHER -> "Sky"
                                        else -> mode.name.lowercase().replaceFirstChar { it.uppercase() }
                                    },
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("TEMPERATURE UNIT", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TempUnit.entries.forEach { unit ->
                            val active = tempUnit == unit
                            Surface(
                                onClick = { onSelectTempUnit(unit) },
                                shape = RoundedCornerShape(999.dp),
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = unit.label,
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("BATTERY-FIRST BACKGROUND SYNC", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Single-wakeup periodic sync", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text("Updates cache & widgets in one Doze-friendly wakeup", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(
                            checked = syncSettings.enabled,
                            onCheckedChange = { enabled -> onUpdateSync(syncSettings.copy(enabled = enabled)) }
                        )
                    }

                    if (syncSettings.enabled) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SyncPolicy.SUPPORTED_INTERVALS_MINUTES.forEach { mins ->
                                val active = syncSettings.intervalMinutes == mins
                                Surface(
                                    onClick = { onUpdateSync(syncSettings.copy(intervalMinutes = mins)) },
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        text = formatSyncIntervalShort(mins),
                                        color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Pause on low battery", style = MaterialTheme.typography.bodyMedium)
                                Text("Skips background sync below 15% battery", style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(
                                checked = syncSettings.pauseOnLowBattery,
                                onCheckedChange = { pause -> onUpdateSync(syncSettings.copy(pauseOnLowBattery = pause)) }
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("NOTIFICATIONS", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Next-hour precipitation", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text("Alerts when > 30% chance in the next hour, with amount if specified", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(
                            checked = precipAlertsEnabled,
                            onCheckedChange = { wantEnabled ->
                                if (!wantEnabled) {
                                    onTogglePrecipAlerts(false)
                                    notifMessage = null
                                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    !PrecipitationNotifier.canPostNotifications(context)
                                ) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    onTogglePrecipAlerts(true)
                                    notifMessage = "Uses your background sync schedule (zero extra wakeups)."
                                }
                            }
                        )
                    }
                    if (precipAlertsEnabled) {
                        TextButton(
                            onClick = {
                                val sent = PrecipitationNotifier.sendTestNotification(context, locationName, tempUnit)
                                notifMessage = if (sent) "Test notification sent."
                                else "Allow notifications in system settings to test alerts."
                            }
                        ) {
                            Text("Send test notification")
                        }
                    }
                    notifMessage?.let { msg ->
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }

                Button(
                    onClick = onOpenWidgetStudio,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Preview & Add Home Screen Widget", fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@Composable
private fun WidgetStudioDialog(
    state: ForecastUiState,
    selectedMode: ThemeMode,
    tempUnit: TempUnit,
    context: Context,
    onDismiss: () -> Unit
) {
    val periods = state.snapshot?.periods.orEmpty()
    val zone = state.snapshot?.timeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()
    val now = remember { Instant.now() }
    val localHour = now.atZone(zone).hour
    val current = currentPeriod(periods, now) ?: periods.firstOrNull()
    val isDaytime = current?.let { isPeriodDaytime(it, zone) } ?: (localHour in 6..19)
    val iconState = weatherIconStateForForecast(current?.shortForecast, isDaytime)
    val days = remember(periods, state.snapshot?.timeZoneId) { groupForecastDays(periods, state.snapshot?.timeZoneId) }
    val summary = if (current != null) {
        WeatherWidgetProvider.buildNaturalSummary(current, days, zone, now, tempUnit)
    } else {
        "Sunny tomorrow. High of 48°"
    }
    val fourDays = WeatherWidgetProvider.buildFourDayRows(days, zone, tempUnit).ifEmpty {
        listOf(
            WeatherWidgetProvider.DayForecastRowData("Sun", R.drawable.ic_w_sun, R.drawable.ic_w_moon, "45°", "28°"),
            WeatherWidgetProvider.DayForecastRowData("Mon", R.drawable.ic_w_sun, R.drawable.ic_w_partly_cloudy_night, "48°", "28°"),
            WeatherWidgetProvider.DayForecastRowData("Tue", R.drawable.ic_w_partly_cloudy_day, R.drawable.ic_w_moon, "47°", "27°"),
            WeatherWidgetProvider.DayForecastRowData("Wed", R.drawable.ic_w_partly_cloudy_day, R.drawable.ic_w_partly_cloudy_night, "49°", "32°")
        )
    }

    var pinMessage by remember { mutableStateOf<String?>(null) }
    val pinSupported = remember(context) { WeatherWidgetProvider.isPinSupported(context) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Home Screen Widget", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Reflects the current weather with an always-readable atmospheric gradient, dual day/night 4-day icons, and zero background polling.",
                    style = MaterialTheme.typography.bodySmall
                )
                WidgetLivePreviewCard(
                    locationName = state.location.name ?: "Des Moines, IA",
                    currentTemp = current?.temperature?.let { tempUnit.formatShort(it, current.temperatureUnit) } ?: "35°",
                    summaryLine = summary,
                    heroIconRes = WeatherWidgetProvider.widgetIconRes(iconState, isDaytime),
                    dailyRows = fourDays,
                    weatherState = iconState,
                    isDaytime = isDaytime,
                    localHour = localHour
                )
                pinMessage?.let { msg ->
                    Text(text = msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                Button(
                    onClick = {
                        WeatherWidgetProvider.refresh(context)
                        val pinned = WeatherWidgetProvider.requestPin(context)
                        pinMessage = if (pinned) {
                            "Follow your launcher prompt to place the Freedom! Weather widget."
                        } else {
                            "Long-press your home screen → Widgets → Freedom! Weather to add it."
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (pinSupported) "Add Widget to Home Screen" else "How to Add Widget",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun LocationPickerDialog(
    state: ForecastUiState,
    viewModel: MainScreenViewModel,
    context: Context,
    onDismiss: () -> Unit
) {
    val saved = SelectedPlaceStore.saved(context)
    val scope = rememberCoroutineScope()
    var locationMessage by remember { mutableStateOf<String?>(null) }
    var resolvingLocation by remember { mutableStateOf(false) }

    val useLocation: () -> Unit = {
        resolvingLocation = true
        locationMessage = "Getting a coarse fix… Runs only while the app is open."
        scope.launch {
            try {
                val place = ForegroundLocationResolver(context).resolve()
                SelectedPlaceStore.select(context, place)
                viewModel.selectLocation(place)
                WeatherWidgetProvider.refresh(context)
                locationMessage = "Saved for weather and widget updates. No background location tracking."
                resolvingLocation = false
            } catch (error: LocationTimeoutException) {
                locationMessage = error.message
                resolvingLocation = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                locationMessage = error.message ?: "Location unavailable. Search for a city or ZIP code instead."
                resolvingLocation = false
            }
        }
    }

    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
        ) {
            useLocation()
        } else {
            resolvingLocation = false
            locationMessage = "Location permission declined. You can still search by city or ZIP."
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose a US location", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Uses approximate location only when tapped. No background tracking.",
                    style = MaterialTheme.typography.bodySmall
                )
                Button(
                    enabled = !resolvingLocation,
                    onClick = {
                        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        if (coarse || fine) useLocation()
                        else locationPermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (resolvingLocation) "Getting location…" else "Use current location")
                }
                locationMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::updateSearchQuery,
                    label = { Text("City or ZIP code") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = viewModel::searchPlaces,
                        enabled = !state.isSearching && state.searchQuery.trim().length >= 2
                    ) {
                        Text(if (state.isSearching) "Searching…" else "Search")
                    }
                    if (state.isSearching) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
                state.searchError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                state.searchResults.forEach { result ->
                    TextButton(onClick = {
                        SelectedPlaceStore.select(context, result.location)
                        viewModel.selectLocation(result.location)
                        WeatherWidgetProvider.refresh(context)
                        onDismiss()
                    }) {
                        Text(result.location.name ?: "US location")
                    }
                }
                if (saved.isNotEmpty()) {
                    Text("SAVED PLACES", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    saved.forEach { place ->
                        TextButton(onClick = {
                            SelectedPlaceStore.select(context, place)
                            viewModel.selectLocation(place)
                            WeatherWidgetProvider.refresh(context)
                            onDismiss()
                        }) {
                            Text(place.name ?: "Saved location")
                        }
                    }
                }
                TextButton(onClick = {
                    SelectedPlaceStore.restoreDefault(context)
                    viewModel.selectLocation(NwsWeatherRepository.DEFAULT_LOCATION)
                    WeatherWidgetProvider.refresh(context)
                    onDismiss()
                }) {
                    Text("Use default · Des Moines, IA")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

private fun formatSyncIntervalShort(minutes: Int): String = when {
    minutes >= 60 && minutes % 60 == 0 -> "${minutes / 60}h"
    else -> "${minutes}m"
}

private fun severityRank(value: String?): Int = when (value?.lowercase()) {
    "extreme" -> 0
    "severe" -> 1
    "moderate" -> 2
    "minor" -> 3
    "unknown" -> 4
    else -> 5
}

private fun formatAlertTimestamp(value: String): String =
    runCatching { ALERT_TIME_FMT.format(Instant.parse(value)) }.getOrDefault(value)

// ── Rich Compose Previews (for visual verification in Android Compose Preview pane) ──

private fun samplePreviewUiState(): ForecastUiState {
    val now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.HOURS)
    val periods = listOf(
        NwsHourlyPeriod(now.toString(), now.plusSeconds(3600).toString(), 72.0, "F", "8 mph", "NW", "Partly Cloudy", null, 10.0),
        NwsHourlyPeriod(now.plusSeconds(3600).toString(), now.plusSeconds(7200).toString(), 74.0, "F", "9 mph", "NW", "Sunny", null, 5.0),
        NwsHourlyPeriod(now.plusSeconds(7200).toString(), now.plusSeconds(10800).toString(), 76.0, "F", "10 mph", "W", "Partly Cloudy", null, 15.0),
        NwsHourlyPeriod(now.plusSeconds(10800).toString(), now.plusSeconds(14400).toString(), 75.0, "F", "11 mph", "W", "Chance Rain Showers", null, 35.0),
        NwsHourlyPeriod(now.plusSeconds(14400).toString(), now.plusSeconds(18000).toString(), 71.0, "F", "12 mph", "W", "Light Rain", null, 60.0),
        NwsHourlyPeriod(now.plusSeconds(18000).toString(), now.plusSeconds(21600).toString(), 68.0, "F", "8 mph", "NW", "Mostly Cloudy", null, 20.0),
        NwsHourlyPeriod(now.plusSeconds(21600).toString(), now.plusSeconds(25200).toString(), 65.0, "F", "7 mph", "NW", "Clear", null, 5.0),
        NwsHourlyPeriod(now.plusSeconds(86400).toString(), now.plusSeconds(90000).toString(), 79.0, "F", "7 mph", "S", "Sunny", null, 5.0),
        NwsHourlyPeriod(now.plusSeconds(90000).toString(), now.plusSeconds(93600).toString(), 61.0, "F", "6 mph", "S", "Clear", null, 0.0),
        NwsHourlyPeriod(now.plusSeconds(172800).toString(), now.plusSeconds(176400).toString(), 66.0, "F", "14 mph", "NW", "Thunderstorms Likely", null, 75.0),
        NwsHourlyPeriod(now.plusSeconds(176400).toString(), now.plusSeconds(180000).toString(), 54.0, "F", "10 mph", "NW", "Light Rain", null, 50.0)
    )
    return ForecastUiState(
        snapshot = WeatherSnapshot(
            location = GeoLocation(41.6005, -93.6091, "Des Moines, IA"),
            periods = periods,
            fetchedAtIso = now.toString(),
            source = WeatherDataSource.NETWORK,
            isStale = false,
            timeZoneId = "America/Chicago",
            gridForecast = ForecastGridSnapshot(
                readings = listOf(
                    GridMetricReading(
                        metric = GridMetric.APPARENT_TEMPERATURE,
                        value = 21.1,
                        start = now,
                        end = now.plusSeconds(3600),
                        hourStart = now
                    )
                )
            )
        ),
        isLoading = false,
        isRefreshing = false,
        alerts = AlertsSnapshot(emptyList(), now.toString(), isStale = false),
        alertsLoading = false,
        location = GeoLocation(41.6005, -93.6091, "Des Moines, IA"),
        openMeteo = OpenMeteoSnapshot(
            airQuality = AirQualityFeature(
                readings = PollutantReadings(
                    usAqi = 37.0,
                    pm25 = 7.0,
                    pm10 = 11.4,
                    ozone = 48.0,
                    nitrogenDioxide = 12.2,
                    sulphurDioxide = 2.1,
                    carbonMonoxide = 190.0,
                    units = mapOf("pm2_5" to "µg/m³", "pm10" to "µg/m³", "ozone" to "µg/m³"),
                    validTime = "2026-06-01T12:00",
                    timeZone = "America/Chicago",
                    usAqiPm25 = 37.0,
                    usAqiPm10 = 12.0,
                    usAqiOzone = 29.0,
                    usAqiNitrogenDioxide = 14.0,
                    usAqiSulphurDioxide = 3.0,
                    usAqiCarbonMonoxide = 2.0
                ),
                freshness = FeatureFreshness.FRESH,
                fetchedAtIso = now.toString(),
                message = null
            ),
            uv = UvFeature(4.8, "2026-06-01T12:00", FeatureFreshness.FRESH, now.toString(), null),
            precipitation = PrecipitationFeature(
                points = listOf(PrecipitationPoint("12:15", 0.0), PrecipitationPoint("12:30", 0.0)),
                freshness = FeatureFreshness.FRESH,
                fetchedAtIso = now.toString(),
                unit = "mm",
                message = null
            )
        ),
        observation = ObservationSnapshot(
            location = GeoLocation(41.6005, -93.6091, "Des Moines, IA"),
            observation = NwsStationObservation(
                stationId = "KDSM",
                stationName = "Des Moines Int'l",
                observedAtIso = now.toString(),
                temperatureC = 22.2,
                dewpointC = 12.0,
                relativeHumidityPercent = 52.0,
                windSpeedMps = 3.8,
                windGustMps = 6.2,
                windDirectionDegrees = 315.0,
                barometricPressurePa = 101520.0,
                visibilityMeters = 16093.0,
                precipitationLastHourMm = 0.0,
                heatIndexC = null,
                windChillC = null
            ),
            fetchedAtIso = now.toString(),
            freshness = FeatureFreshness.FRESH,
            source = "KDSM",
            message = null
        )
    )
}

@Preview(name = "AMOLED Wear OS Style", showBackground = true, widthDp = 412, heightDp = 915)
@Composable
fun MainScreenOledPreview() {
    WeatherTheme(darkTheme = true) {
        ForecastScreenContent(
            state = samplePreviewUiState(),
            selectedMode = ThemeMode.OLED,
            tempUnit = TempUnit.FAHRENHEIT,
            syncSettings = SyncPolicy.SyncSettings(enabled = true, intervalMinutes = 60),
            onRefresh = {},
            onOpenLocation = {},
            onOpenSettings = {},
            onOpenWidgetStudio = {},
            onOpenAlertUri = {},
            autoLoadRadar = false
        )
    }
}

@Preview(name = "AQI Breakdown Expanded", showBackground = true, widthDp = 412, heightDp = 915)
@Composable
fun MainScreenAqiExpandedPreview() {
    WeatherTheme(darkTheme = true) {
        ForecastScreenContent(
            state = samplePreviewUiState(),
            selectedMode = ThemeMode.OLED,
            tempUnit = TempUnit.FAHRENHEIT,
            syncSettings = SyncPolicy.SyncSettings(enabled = true, intervalMinutes = 60),
            onRefresh = {},
            onOpenLocation = {},
            onOpenSettings = {},
            onOpenWidgetStudio = {},
            onOpenAlertUri = {},
            initialAqiExpanded = true,
            autoLoadRadar = false
        )
    }
}

@Preview(name = "Radar Scrubber (OLED)", showBackground = true, backgroundColor = 0xFF000000, widthDp = 412, heightDp = 560)
@Composable
fun RadarScrubberPreview() {
    val tokens = weatherTokens(ThemeMode.OLED, darkSystem = true, sky = SkyCondition.CLOUDY)
    val controller = remember { RadarUiController().apply { frame = 3 } }
    WeatherTheme(darkTheme = true) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(tokens.bg)
                .padding(18.dp)
        ) {
            RadarSection(controller = controller, t = tokens)
        }
    }
}

@Preview(name = "Widget Showcase (Weather Gradients)", showBackground = true, backgroundColor = 0xFF0A0C10, widthDp = 390, heightDp = 660)
@Composable
fun WidgetShowcasePreview() {
    val nightRows = listOf(
        WeatherWidgetProvider.DayForecastRowData("Sun", R.drawable.ic_w_sun, R.drawable.ic_w_moon, "45°", "28°"),
        WeatherWidgetProvider.DayForecastRowData("Mon", R.drawable.ic_w_sun, R.drawable.ic_w_partly_cloudy_night, "48°", "28°"),
        WeatherWidgetProvider.DayForecastRowData("Tue", R.drawable.ic_w_partly_cloudy_day, R.drawable.ic_w_moon, "47°", "27°"),
        WeatherWidgetProvider.DayForecastRowData("Wed", R.drawable.ic_w_partly_cloudy_day, R.drawable.ic_w_partly_cloudy_night, "49°", "32°")
    )
    val sunnyRows = listOf(
        WeatherWidgetProvider.DayForecastRowData("Thu", R.drawable.ic_w_sun, R.drawable.ic_w_moon, "78°", "56°"),
        WeatherWidgetProvider.DayForecastRowData("Fri", R.drawable.ic_w_partly_cloudy_day, R.drawable.ic_w_partly_cloudy_night, "75°", "54°"),
        WeatherWidgetProvider.DayForecastRowData("Sat", R.drawable.ic_w_rain, R.drawable.ic_w_rain, "67°", "51°"),
        WeatherWidgetProvider.DayForecastRowData("Sun", R.drawable.ic_w_sun, R.drawable.ic_w_moon, "72°", "52°")
    )
    val rainRows = listOf(
        WeatherWidgetProvider.DayForecastRowData("Sat", R.drawable.ic_w_rain, R.drawable.ic_w_rain, "62°", "49°"),
        WeatherWidgetProvider.DayForecastRowData("Sun", R.drawable.ic_w_storm, R.drawable.ic_w_cloudy, "65°", "51°"),
        WeatherWidgetProvider.DayForecastRowData("Mon", R.drawable.ic_w_partly_cloudy_day, R.drawable.ic_w_moon, "70°", "53°"),
        WeatherWidgetProvider.DayForecastRowData("Tue", R.drawable.ic_w_sun, R.drawable.ic_w_moon, "74°", "55°")
    )
    WeatherTheme(darkTheme = true) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0A0C10))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            WidgetLivePreviewCard(
                locationName = "Urbandale",
                currentTemp = "35°",
                summaryLine = "Sunny tomorrow. High of 48°",
                heroIconRes = R.drawable.ic_w_moon,
                dailyRows = nightRows,
                weatherState = WeatherIconState.CLEAR_NIGHT,
                isDaytime = false,
                localHour = 21
            )
            WidgetLivePreviewCard(
                locationName = "Des Moines",
                currentTemp = "74°",
                summaryLine = "Sunny today. High of 78°",
                heroIconRes = R.drawable.ic_w_sun,
                dailyRows = sunnyRows,
                weatherState = WeatherIconState.CLEAR_DAY,
                isDaytime = true,
                localHour = 13
            )
            WidgetLivePreviewCard(
                locationName = "Urbandale",
                currentTemp = "59°",
                summaryLine = "Rain today. High of 62°",
                heroIconRes = R.drawable.ic_w_rain,
                dailyRows = rainRows,
                weatherState = WeatherIconState.RAIN,
                isDaytime = true,
                localHour = 15
            )
        }
    }
}
