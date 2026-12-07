package com.example.weather.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.weather.data.NwsWeatherRepository
import com.example.weather.data.PersistentWeatherCache
import com.example.weather.data.NwsAlertsRepository
import com.example.weather.data.PersistentAlertsCache
import com.example.weather.data.SelectedPlaceStore
import com.example.weather.data.UrlConnectionNwsHttpTransport
import com.example.weather.data.WeatherRepositoryException
import com.example.weather.data.WeatherDataSource
import kotlinx.coroutines.CancellationException
import com.example.weather.widget.WeatherWidgetProvider
import java.io.File

class WeatherSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!SyncSettingsStore.read(applicationContext).enabled) return Result.success()
        return try {
            val transport = UrlConnectionNwsHttpTransport()
            val location = SelectedPlaceStore.selected(applicationContext)
            val repository = NwsWeatherRepository(
                transport,
                PersistentWeatherCache(File(applicationContext.filesDir, "weather_cache.json"))
            )
            val snapshot = repository.fetchWeather(location)
            NwsAlertsRepository(transport, PersistentAlertsCache(File(applicationContext.filesDir, "alerts_cache.json"))).fetch(location)
            WeatherWidgetProvider.refresh(applicationContext)
            if (snapshot.source == WeatherDataSource.CACHE) Result.retry() else Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: WeatherRepositoryException) {
            Result.retry()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
