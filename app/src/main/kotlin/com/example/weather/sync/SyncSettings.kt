package com.example.weather.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object SyncSettingsStore {
    private const val PREFS = "weather_sync"
    private const val ENABLED = "enabled"
    private const val INTERVAL = "interval_minutes"
    private const val PAUSE_LOW_BATTERY = "pause_low_battery"

    fun read(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).let {
        SyncPolicy.SyncSettings(
            enabled = it.getBoolean(ENABLED, false),
            intervalMinutes = it.getInt(INTERVAL, SyncPolicy.DEFAULT_INTERVAL_MINUTES),
            pauseOnLowBattery = it.getBoolean(PAUSE_LOW_BATTERY, true)
        )
    }.let(SyncPolicy::persistedSettings)

    fun save(context: Context, settings: SyncPolicy.SyncSettings): SyncPolicy.SyncSettings {
        val normalized = SyncPolicy.persistedSettings(settings)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(ENABLED, normalized.enabled)
            .putInt(INTERVAL, normalized.intervalMinutes)
            .putBoolean(PAUSE_LOW_BATTERY, normalized.pauseOnLowBattery)
            .apply()
        SyncScheduler.apply(context, normalized)
        return normalized
    }
}

object SyncScheduler {
    const val UNIQUE_WORK_NAME = "weather_periodic_sync"
    const val IMMEDIATE_WORK_NAME = "weather_immediate_sync"

    fun apply(context: Context, settings: SyncPolicy.SyncSettings) {
        val decision = SyncPolicy.decide(settings)
        if (decision.action == SyncPolicy.Action.CANCEL) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(decision.requiresBatteryNotLow)
            .build()
        // Flex window lets Android Doze batch the wakeup with other radio activity
        val request = PeriodicWorkRequestBuilder<WeatherSyncWorker>(
            repeatInterval = decision.normalizedIntervalMinutes.toLong(),
            repeatIntervalTimeUnit = TimeUnit.MINUTES,
            flexTimeInterval = decision.flexIntervalMinutes,
            flexTimeIntervalUnit = TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun triggerImmediateSync(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<WeatherSyncWorker>()
            .setConstraints(constraints)
            .setInputData(Data.Builder().putBoolean(WeatherSyncWorker.KEY_FORCE_REFRESH, true).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }
}
