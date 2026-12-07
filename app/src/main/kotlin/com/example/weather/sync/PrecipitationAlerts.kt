package com.example.weather.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.weather.MainActivity
import com.example.weather.R
import com.example.weather.data.NwsHourlyPeriod
import com.example.weather.data.OpenMeteoSnapshot
import com.example.weather.data.WeatherSnapshot
import com.example.weather.ui.theme.TempUnit
import com.example.weather.ui.theme.ThemePreferenceStore
import java.time.Instant
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

data class PrecipitationAlertMessage(
    val title: String,
    val body: String,
    val chancePercent: Int?,
    val amountMm: Double?
)

object PrecipitationAlertStore {
    private const val PREFS = "weather_notifications"
    private const val ENABLED = "next_hour_precip_enabled"
    private const val LAST_NOTIFIED_MS = "next_hour_precip_last_ms"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(ENABLED, enabled)
            .apply()
    }

    fun lastNotifiedAtMillis(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(LAST_NOTIFIED_MS, 0L)

    fun recordNotified(context: Context, epochMillis: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(LAST_NOTIFIED_MS, epochMillis)
            .apply()
    }

    fun clearCooldown(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(LAST_NOTIFIED_MS)
            .apply()
    }
}

/**
 * Pure evaluator for next-hour precipitation alerts.
 * Fires when next-hour probability is strictly above 30% (or measurable rain >= 0.2 mm
 * when probability is absent), displaying the % chance (> 30%) and expected amount when specified.
 */
object PrecipitationAlertEvaluator {
    const val CHANCE_THRESHOLD_PERCENT = 30
    const val MIN_MEASURABLE_MM = 0.2
    val COOLDOWN_MILLIS: Long = TimeUnit.HOURS.toMillis(2)

    fun evaluate(
        locationName: String?,
        periods: List<NwsHourlyPeriod>,
        openMeteo: OpenMeteoSnapshot?,
        now: Instant,
        tempUnit: TempUnit
    ): PrecipitationAlertMessage? {
        val windowEnd = now.plusSeconds(3600)
        val nextHourPeriods = periods.filter { period ->
            val start = runCatching { Instant.parse(period.startTimeIso) }.getOrNull() ?: return@filter false
            val end = period.endTimeIso?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: start.plusSeconds(3600)
            // Period overlaps [now, now + 60m]
            end.isAfter(now) && start.isBefore(windowEnd)
        }

        val chancePercent = nextHourPeriods
            .mapNotNull { it.precipitationProbability }
            .maxOrNull()
            ?.roundToInt()
            ?.coerceIn(0, 100)

        // Check expected amount from Open-Meteo 15-min forecast (next 4 slots = 60 min) and NWS quantitative precip
        val openMeteoMm = openMeteo?.precipitation?.points
            ?.take(4)
            ?.sumOf { it.amount.coerceAtLeast(0.0) }
            ?.takeIf { it > 0.0 }

        val nwsMm = nextHourPeriods
            .mapNotNull { period ->
                val raw = period.quantitativePrecipitation?.takeIf { it > 0.0 } ?: return@mapNotNull null
                convertToMm(raw, period.quantitativePrecipitationUnit)
            }
            .maxOrNull()

        val expectedMm = listOfNotNull(openMeteoMm, nwsMm).maxOrNull()?.takeIf { it >= 0.05 }

        // Enforce threshold: strictly above 30% when probability is reported
        val shouldAlert = when {
            chancePercent != null -> chancePercent > CHANCE_THRESHOLD_PERCENT
            expectedMm != null -> expectedMm >= MIN_MEASURABLE_MM
            else -> false
        }
        if (!shouldAlert) return null

        val precipKind = inferPrecipKind(nextHourPeriods.mapNotNull { it.shortForecast })
        val place = locationName?.substringBefore(",")?.trim()?.takeIf { it.isNotEmpty() } ?: "your area"
        val title = "$precipKind expected in $place"

        val parts = mutableListOf<String>()
        if (chancePercent != null && chancePercent > CHANCE_THRESHOLD_PERCENT) {
            parts += "$chancePercent% chance"
        }
        if (expectedMm != null) {
            parts += "~${formatAmount(expectedMm, tempUnit)}"
        }
        val body = "${parts.joinToString(" · ")} in the next hour"

        return PrecipitationAlertMessage(
            title = title,
            body = body,
            chancePercent = chancePercent?.takeIf { it > CHANCE_THRESHOLD_PERCENT },
            amountMm = expectedMm
        )
    }

    internal fun formatAmount(mm: Double, tempUnit: TempUnit): String = when (tempUnit) {
        TempUnit.FAHRENHEIT -> {
            val inches = mm / 25.4
            if (inches < 0.01) "<0.01 in" else String.format(Locale.US, "%.2f in", inches)
        }
        TempUnit.CELSIUS -> String.format(Locale.US, "%.1f mm", mm)
    }

    private fun convertToMm(value: Double, unitCode: String?): Double {
        val u = unitCode?.lowercase(Locale.ROOT).orEmpty()
        return when {
            "in" in u -> value * 25.4
            "cm" in u -> value * 10.0
            "m" == u || u.endsWith(":m") -> value * 1000.0
            else -> value
        }
    }

    private fun inferPrecipKind(forecasts: List<String>): String {
        val joined = forecasts.joinToString(" ").lowercase(Locale.ROOT)
        return when {
            "thunder" in joined || "storm" in joined -> "Storms"
            "snow" in joined || "blizzard" in joined || "flurries" in joined -> "Snow"
            "sleet" in joined || "freezing" in joined || "ice" in joined -> "Wintry mix"
            "drizzle" in joined -> "Drizzle"
            "rain" in joined || "shower" in joined -> "Rain"
            else -> "Precipitation"
        }
    }
}

object PrecipitationNotifier {
    const val CHANNEL_ID = "next_hour_precipitation"
    const val NOTIFICATION_ID = 4101

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Next-Hour Precipitation",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Alerts when rain, snow, or storms are expected in the next hour."
        }
        manager.createNotificationChannel(channel)
    }

    fun notifyIfNeeded(
        context: Context,
        snapshot: WeatherSnapshot,
        openMeteo: OpenMeteoSnapshot?,
        now: Instant = Instant.now()
    ): Boolean {
        if (!PrecipitationAlertStore.isEnabled(context)) return false
        if (!canPostNotifications(context)) return false

        val tempUnit = ThemePreferenceStore.readTempUnit(context)
        val alert = PrecipitationAlertEvaluator.evaluate(
            locationName = snapshot.location.name,
            periods = snapshot.periods,
            openMeteo = openMeteo,
            now = now,
            tempUnit = tempUnit
        )

        if (alert == null) {
            // Dry window resets cooldown so a later storm alerts right away
            PrecipitationAlertStore.clearCooldown(context)
            return false
        }

        val nowMs = now.toEpochMilli()
        val lastMs = PrecipitationAlertStore.lastNotifiedAtMillis(context)
        if (lastMs > 0L && (nowMs - lastMs) < PrecipitationAlertEvaluator.COOLDOWN_MILLIS) {
            return false
        }

        postNotification(context, alert)
        PrecipitationAlertStore.recordNotified(context, nowMs)
        return true
    }

    fun sendTestNotification(context: Context, locationName: String?, tempUnit: TempUnit): Boolean {
        if (!canPostNotifications(context)) return false
        val place = locationName?.substringBefore(",")?.trim()?.takeIf { it.isNotEmpty() } ?: "your area"
        val sampleAmount = PrecipitationAlertEvaluator.formatAmount(3.1, tempUnit)
        postNotification(
            context,
            PrecipitationAlertMessage(
                title = "Rain expected in $place",
                body = "65% chance · ~$sampleAmount in the next hour (test alert)",
                chancePercent = 65,
                amountMm = 3.1
            )
        )
        return true
    }

    private fun postNotification(context: Context, alert: PrecipitationAlertMessage) {
        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val launch = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_weather_rain)
            .setContentTitle(alert.title)
            .setContentText(alert.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(launch)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }
}
