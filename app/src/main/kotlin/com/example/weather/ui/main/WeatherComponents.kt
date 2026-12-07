package com.example.weather.ui.main

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.weather.R
import com.example.weather.data.NwsHourlyPeriod
import com.example.weather.data.ObservationSnapshot
import com.example.weather.data.OpenMeteoSnapshot
import com.example.weather.data.PollutantReadings
import com.example.weather.data.FeatureFreshness
import com.example.weather.ui.theme.PollutantBreakdownItem
import com.example.weather.ui.theme.SkyCondition
import com.example.weather.ui.theme.TempUnit
import com.example.weather.ui.theme.ThemeMode
import com.example.weather.ui.theme.WeatherIconState
import com.example.weather.ui.theme.WeatherTokens
import com.example.weather.ui.theme.aqiAccentColor
import com.example.weather.ui.theme.aqiAdvisoryText
import com.example.weather.ui.theme.aqiCategoryLabel
import com.example.weather.ui.theme.focusedPollutants
import com.example.weather.ui.theme.isPeriodDaytime
import com.example.weather.ui.theme.primaryDriver
import com.example.weather.ui.theme.rankedPollutants
import com.example.weather.ui.theme.uvAccentColor
import com.example.weather.ui.theme.uvCategoryLabel
import com.example.weather.ui.theme.weatherIconColorFilter
import com.example.weather.ui.theme.weatherIconStateForForecast
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val COMPACT_HOUR_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("ha", Locale.US)

internal fun Modifier.freedomCard(
    t: WeatherTokens,
    backgroundColor: Color = t.card,
    cornerRadiusDp: Int = 20,
    borderColor: Color = if (t.bg == Color(0xFF000000)) t.oledBorder else t.line
): Modifier {
    val shape = RoundedCornerShape(cornerRadiusDp.dp)
    return this
        .clip(shape)
        .background(backgroundColor, shape)
        .border(1.dp, borderColor, shape)
}

@Composable
internal fun AqiCircleBadge(
    usAqi: Int,
    isExpanded: Boolean,
    t: WeatherTokens,
    onClick: () -> Unit
) {
    val accent = aqiAccentColor(usAqi)
    val fill = if (isExpanded) accent.copy(alpha = 0.22f) else t.elevated
    Column(
        modifier = Modifier
            .size(50.dp)
            .clip(CircleShape)
            .background(fill, CircleShape)
            .border(width = if (isExpanded) 2.dp else 1.5.dp, color = accent, shape = CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "US Air Quality Index $usAqi, ${aqiCategoryLabel(usAqi)}" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "AQI",
            fontSize = 9.sp,
            lineHeight = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
            color = accent,
            maxLines = 1
        )
        Text(
            text = usAqi.toString(),
            fontSize = 15.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Bold,
            color = t.ink,
            maxLines = 1
        )
    }
}

@Composable
internal fun AqiBreakdownCard(
    readings: PollutantReadings,
    uvValue: Double?,
    t: WeatherTokens,
    onDismiss: () -> Unit
) {
    val usAqi = readings.usAqi?.roundToInt() ?: return
    val accent = aqiAccentColor(usAqi)
    val allPollutants = remember(readings) { readings.rankedPollutants() }
    val focused = remember(allPollutants) { allPollutants.focusedPollutants(minCount = 3) }
    val driver = remember(allPollutants) { allPollutants.primaryDriver() }
    val hasSubIndices = remember(allPollutants) { allPollutants.any { it.subAqi != null } }
    var showAllPollutants by rememberSaveable { mutableStateOf(false) }
    val visiblePollutants = if (showAllPollutants) allPollutants else focused

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .freedomCard(
                t = t,
                backgroundColor = t.elevated,
                cornerRadiusDp = 20,
                borderColor = accent.copy(alpha = 0.65f)
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onDismiss)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(accent, CircleShape)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "US AQI $usAqi · ${aqiCategoryLabel(usAqi)}",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "Hide ▲",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = t.muted,
                maxLines = 1
            )
        }

        if (driver != null && driver.subAqi != null) {
            val driverAccent = aqiAccentColor(driver.subAqi)
            val driverShape = RoundedCornerShape(14.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.card, driverShape)
                    .border(1.dp, driverAccent.copy(alpha = 0.5f), driverShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "MAIN DRIVER",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        color = driverAccent,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${driver.subAqi} · ${driver.categoryLabel.orEmpty()}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = driverAccent,
                        maxLines = 1
                    )
                }
                Text(
                    text = "${driver.displayName} · ${driver.sourceHint}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Text(
            text = aqiAdvisoryText(usAqi),
            fontSize = 12.sp,
            color = t.muted
        )

        visiblePollutants.forEach { reading ->
            PollutantBreakdownRow(
                reading = reading,
                isPrimaryDriver = reading.code == driver?.code,
                t = t
            )
        }

        if (!hasSubIndices && allPollutants.isNotEmpty()) {
            Text(
                text = "Refresh for per-pollutant AQI ratings",
                fontSize = 11.sp,
                color = t.muted
            )
        }

        if (allPollutants.size > focused.size) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showAllPollutants = !showAllPollutants }
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (showAllPollutants) {
                        "Show top drivers ▴"
                    } else {
                        "Show all ${allPollutants.size} pollutants ▾"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.accent,
                    maxLines = 1
                )
            }
        }

        uvValue?.let { uv ->
            val uvColor = uvAccentColor(uv)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(t.card, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "UV Index",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = t.muted,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${formatOneDecimal(uv)} · ${uvCategoryLabel(uv)}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = uvColor
                )
            }
        }

        Text(
            text = "${readings.validTime?.let { "Valid $it" } ?: "Open-Meteo"} · U.S. AQI · Open-Meteo / CAMS",
            fontSize = 10.sp,
            color = t.muted
        )
    }
}

@Composable
private fun PollutantBreakdownRow(
    reading: PollutantBreakdownItem,
    isPrimaryDriver: Boolean,
    t: WeatherTokens
) {
    val subAqi = reading.subAqi
    val detailText = buildString {
        reading.concentration?.let { conc ->
            append("${formatOneDecimal(conc)} ${reading.unit} · ")
        }
        append(reading.sourceHint)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(t.card, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = reading.displayName,
                fontSize = 13.sp,
                fontWeight = if (isPrimaryDriver) FontWeight.Bold else FontWeight.Medium,
                color = t.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (subAqi != null) {
                Text(
                    text = "$subAqi · ${reading.categoryLabel.orEmpty()}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = aqiAccentColor(subAqi),
                    maxLines = 1
                )
            } else if (reading.concentration != null) {
                Text(
                    text = "${formatOneDecimal(reading.concentration)} ${reading.unit}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = t.muted,
                    maxLines = 1
                )
            }
        }

        if (subAqi != null) {
            val progress = (subAqi / 200f).coerceIn(0.06f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .background(t.muted.copy(alpha = 0.2f), RoundedCornerShape(3.dp))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction = progress)
                        .height(5.dp)
                        .background(aqiAccentColor(subAqi), RoundedCornerShape(3.dp))
                )
            }
        }

        Text(
            text = detailText,
            fontSize = 11.sp,
            color = t.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun HourlyGlanceStripCard(
    hours: List<NwsHourlyPeriod>,
    zone: ZoneId,
    tempUnit: TempUnit,
    t: WeatherTokens
) {
    if (hours.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .freedomCard(t = t, backgroundColor = t.card, cornerRadiusDp = 20)
            .padding(horizontal = 10.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "NEXT ${hours.size} HOURS",
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            color = t.muted,
            modifier = Modifier.padding(horizontal = 6.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Top
        ) {
            hours.forEach { period ->
                val hourLabel = remember(period.startTimeIso, zone) {
                    runCatching {
                        Instant.parse(period.startTimeIso).atZone(zone)
                            .format(COMPACT_HOUR_FMT)
                            .lowercase(Locale.US)
                            .replace("am", "a")
                            .replace("pm", "p")
                    }.getOrDefault("—")
                }
                val iconState = remember(period.shortForecast, period.startTimeIso, zone) {
                    weatherIconStateForForecast(period.shortForecast, isPeriodDaytime(period, zone))
                }
                val precip = period.precipitationProbability?.roundToInt() ?: 0
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = hourLabel,
                        fontSize = 12.sp,
                        color = t.muted,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Image(
                        painter = painterResource(iconState.iconRes),
                        contentDescription = iconState.label,
                        colorFilter = weatherIconColorFilter(iconState, t.isLight),
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = period.temperature?.let { tempUnit.formatShort(it, period.temperatureUnit) } ?: "—",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = t.ink,
                        maxLines = 1
                    )
                    if (precip >= 15) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "$precip%",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = t.rain,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ConditionsBentoGrid(
    observation: ObservationSnapshot?,
    observationLoading: Boolean,
    openMeteo: OpenMeteoSnapshot?,
    openMeteoLoading: Boolean,
    tempUnit: TempUnit,
    t: WeatherTokens
) {
    val obs = observation?.observation?.takeIf { observation.freshness == FeatureFreshness.FRESH }
    val uv = openMeteo?.uv?.value
    val precipPoints = openMeteo?.precipitation?.points.orEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "CURRENT CONDITIONS",
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            color = t.muted,
            modifier = Modifier.padding(horizontal = 4.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricTile(
                label = "UV INDEX",
                value = uv?.let { formatOneDecimal(it) } ?: if (openMeteoLoading) "…" else "—",
                subtitle = uv?.let(::uvCategoryLabel) ?: "Open-Meteo",
                accentColor = uv?.let(::uvAccentColor),
                t = t,
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "HUMIDITY",
                value = obs?.relativeHumidityPercent?.let { "${it.roundToInt()}%" } ?: if (observationLoading) "…" else "—",
                subtitle = obs?.dewpointC?.let { "Dew pt ${tempUnit.formatFromCelsius(it)}" } ?: "NWS station",
                accentColor = null,
                t = t,
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val windValue = obs?.windSpeedMps?.let { mps ->
                if (tempUnit == TempUnit.FAHRENHEIT) "${(mps * 2.23694).roundToInt()} mph"
                else "${(mps * 3.6).roundToInt()} km/h"
            } ?: if (observationLoading) "…" else "—"
            val windSub = obs?.windGustMps?.let { gust ->
                if (tempUnit == TempUnit.FAHRENHEIT) "Gust ${(gust * 2.23694).roundToInt()} mph"
                else "Gust ${(gust * 3.6).roundToInt()} km/h"
            } ?: (obs?.stationName ?: "Wind speed")

            val pressureValue = obs?.barometricPressurePa?.let { pa ->
                if (tempUnit == TempUnit.FAHRENHEIT) String.format(Locale.US, "%.2f inHg", pa * 0.0002953)
                else "${(pa / 100.0).roundToInt()} hPa"
            } ?: if (observationLoading) "…" else "—"
            val visSub = obs?.visibilityMeters?.let { m ->
                if (tempUnit == TempUnit.FAHRENHEIT) String.format(Locale.US, "Vis %.1f mi", m / 1609.344)
                else String.format(Locale.US, "Vis %.1f km", m / 1000.0)
            } ?: "Barometric"

            MetricTile(
                label = "WIND",
                value = windValue,
                subtitle = windSub,
                accentColor = null,
                t = t,
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "PRESSURE",
                value = pressureValue,
                subtitle = visSub,
                accentColor = null,
                t = t,
                modifier = Modifier.weight(1f)
            )
        }

        if (precipPoints.isNotEmpty()) {
            val unit = openMeteo?.precipitation?.unit ?: "mm"
            val hasPrecip = precipPoints.any { it.amount > 0.0 }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .freedomCard(t = t, backgroundColor = t.card, cornerRadiusDp = 16)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "NEXT 60 MIN PRECIPITATION",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.7.sp,
                        color = t.muted
                    )
                    Text(
                        text = if (hasPrecip) {
                            precipPoints.take(4).joinToString(" · ") { "${formatOneDecimal(it.amount)} $unit" }
                        } else {
                            "No precipitation expected in the next hour"
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (hasPrecip) t.rain else t.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    subtitle: String,
    accentColor: Color?,
    t: WeatherTokens,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .freedomCard(t = t, backgroundColor = t.card, cornerRadiusDp = 18)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            color = t.muted,
            maxLines = 1
        )
        Text(
            text = value,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = accentColor ?: t.ink,
            maxLines = 1
        )
        Text(
            text = subtitle,
            fontSize = 11.sp,
            color = t.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Live Compose replica of the 4×2 split weather-gradient Home Screen Widget so users
 * can preview its exact appearance before pinning it to the home screen.
 */
@Composable
internal fun WidgetLivePreviewCard(
    locationName: String,
    currentTemp: String,
    summaryLine: String,
    heroIconRes: Int,
    dailyRows: List<com.example.weather.widget.WeatherWidgetProvider.DayForecastRowData>,
    weatherState: WeatherIconState,
    isDaytime: Boolean,
    localHour: Int,
    modifier: Modifier = Modifier
) {
    val gradientColors = when (weatherState) {
        WeatherIconState.THUNDERSTORM -> listOf(Color(0xFF272B57), Color(0xFF1C1F42), Color(0xFF12142E))
        WeatherIconState.RAIN, WeatherIconState.DRIZZLE -> listOf(Color(0xFF24476E), Color(0xFF1A3657), Color(0xFF122742))
        WeatherIconState.SNOW -> listOf(Color(0xFF4B688A), Color(0xFF38506E), Color(0xFF273A52))
        WeatherIconState.FOG -> listOf(Color(0xFF4F5E70), Color(0xFF3C4959), Color(0xFF2D3845))
        WeatherIconState.CLOUDY -> if (isDaytime) {
            listOf(Color(0xFF485A73), Color(0xFF37475E), Color(0xFF283447))
        } else {
            listOf(Color(0xFF162D59), Color(0xFF1E3E73), Color(0xFF12274D))
        }
        WeatherIconState.PARTLY_CLOUDY -> when {
            !isDaytime -> listOf(Color(0xFF162D59), Color(0xFF1E3E73), Color(0xFF12274D))
            localHour in 5..7 -> listOf(Color(0xFF6B4170), Color(0xFF4C3163), Color(0xFF2E224F))
            localHour in 18..19 -> listOf(Color(0xFF5E3066), Color(0xFF3D235C), Color(0xFF221A45))
            else -> listOf(Color(0xFF2C5C96), Color(0xFF204778), Color(0xFF163259))
        }
        WeatherIconState.CLEAR_NIGHT -> listOf(Color(0xFF162D59), Color(0xFF1E3E73), Color(0xFF12274D))
        WeatherIconState.CLEAR_DAY -> when {
            localHour in 5..7 -> listOf(Color(0xFF6B4170), Color(0xFF4C3163), Color(0xFF2E224F))
            localHour in 18..19 -> listOf(Color(0xFF5E3066), Color(0xFF3D235C), Color(0xFF221A45))
            !isDaytime -> listOf(Color(0xFF162D59), Color(0xFF1E3E73), Color(0xFF12274D))
            else -> listOf(Color(0xFF2570D4), Color(0xFF1A57B0), Color(0xFF123F85))
        }
    }
    val shape = RoundedCornerShape(28.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(198.dp)
            .clip(shape)
            .background(Brush.linearGradient(gradientColors), shape)
            .border(1.dp, Color(0x28FFFFFF), shape)
            .padding(horizontal = 18.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Left column: large sculptural weather icon top-right + bold temp, friendly summary, city
        Column(
            modifier = Modifier
                .weight(0.45f)
                .height(168.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Image(
                    painter = painterResource(heroIconRes),
                    contentDescription = weatherState.label,
                    modifier = Modifier.size(48.dp)
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = currentTemp,
                fontSize = 36.sp,
                lineHeight = 38.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = summaryLine,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                color = Color(0xF2FFFFFF),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = locationName,
                fontSize = 13.sp,
                color = Color(0xCCE4EFFA),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Right column: 4-day list with Day + Night icons and High / Low separated by hairline dividers
        Column(
            modifier = Modifier
                .weight(0.55f)
                .height(168.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            dailyRows.take(4).forEachIndexed { index, row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = row.dayShortLabel,
                        fontSize = 13.sp,
                        color = Color(0xCCE4EFFA),
                        maxLines = 1,
                        modifier = Modifier.width(38.dp)
                    )
                    Image(
                        painter = painterResource(row.dayIconRes),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Image(
                        painter = painterResource(row.nightIconRes),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = row.highText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = row.lowText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xDCE6F0FA),
                        maxLines = 1
                    )
                }
                if (index < dailyRows.take(4).lastIndex) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(Color(0x38FFFFFF))
                    )
                }
            }
        }
    }
}

internal fun formatOneDecimal(value: Double): String =
    String.format(Locale.US, "%.1f", value)
