package com.example.weather.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object SyncSettingsStore {
    private const val PREFS = "weather_sync"
    private const val ENABLED = "enabled"
    private const val INTERVAL = "interval_minutes"
    fun read(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).let {
        SyncPolicy.SyncSettings(it.getBoolean(ENABLED, false), it.getInt(INTERVAL, SyncPolicy.DEFAULT_INTERVAL_MINUTES))
    }.let(SyncPolicy::persistedSettings)
    fun save(context: Context, settings: SyncPolicy.SyncSettings): SyncPolicy.SyncSettings {
        val normalized = SyncPolicy.persistedSettings(settings)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(ENABLED, normalized.enabled).putInt(INTERVAL, normalized.intervalMinutes).apply()
        SyncScheduler.apply(context, normalized)
        return normalized
    }
}

object SyncScheduler {
    const val UNIQUE_WORK_NAME = "weather_periodic_sync"
    fun apply(context: Context, settings: SyncPolicy.SyncSettings) {
        val decision = SyncPolicy.decide(settings)
        if (decision.action == SyncPolicy.Action.CANCEL) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val request = PeriodicWorkRequestBuilder<WeatherSyncWorker>(decision.normalizedIntervalMinutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(UNIQUE_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
