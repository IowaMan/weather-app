package com.example.weather.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.weather.data.NwsAlertsRepository
import com.example.weather.data.NwsWeatherRepository
import com.example.weather.data.OpenMeteoRepository
import com.example.weather.data.PersistentAlertsCache
import com.example.weather.data.PersistentOpenMeteoCache
import com.example.weather.data.PersistentWeatherCache
import com.example.weather.data.SelectedPlaceStore
import com.example.weather.data.UrlConnectionNwsHttpTransport
import com.example.weather.data.WeatherDataSource
import com.example.weather.data.WeatherRepositoryException
import com.example.weather.widget.WeatherWidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.io.File

/**
 * Single-wakeup worker aligned with Freedom! Weather Wear OS performance guidelines:
 * fetches NWS forecast, NWS alerts, and Open-Meteo AQI/UV concurrently in one radio
 * wakeup, persists local caches, and pushes fresh data to all home screen widgets.
 */
class WeatherSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val forceRefresh = inputData.getBoolean(KEY_FORCE_REFRESH, false)
        if (!forceRefresh && !SyncSettingsStore.read(applicationContext).enabled) return Result.success()
        return try {
            val transport = UrlConnectionNwsHttpTransport()
            val location = SelectedPlaceStore.selected(applicationContext)
            val repository = NwsWeatherRepository(
                transport,
                PersistentWeatherCache(File(applicationContext.filesDir, "weather_cache.json"))
            )
            val alertsRepository = NwsAlertsRepository(
                transport,
                PersistentAlertsCache(File(applicationContext.filesDir, "alerts_cache.json"))
            )
            val openMeteoRepository = OpenMeteoRepository(
                cache = PersistentOpenMeteoCache(File(applicationContext.filesDir, "open_meteo_cache.json"))
            )

            val (snapshot, openMeteo) = coroutineScope {
                val weatherDeferred = async { repository.fetchWeather(location) }
                val alertsDeferred = async { runCatching { alertsRepository.fetch(location) }.getOrNull() }
                val openMeteoDeferred = async { runCatching { openMeteoRepository.fetch(location) }.getOrNull() }

                val weather = weatherDeferred.await()
                alertsDeferred.await()
                val om = openMeteoDeferred.await()
                weather to om
            }

            WeatherWidgetProvider.refreshBlocking(applicationContext)
            runCatching {
                PrecipitationNotifier.notifyIfNeeded(applicationContext, snapshot, openMeteo)
            }
            if (snapshot.source == WeatherDataSource.CACHE) {
                if (runAttemptCount < 2) Result.retry() else Result.failure()
            } else {
                Result.success()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: WeatherRepositoryException) {
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        } catch (_: Exception) {
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val KEY_FORCE_REFRESH = "force_refresh"
    }
}
