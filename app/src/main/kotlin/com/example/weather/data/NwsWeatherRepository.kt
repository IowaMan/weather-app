package com.example.weather.data

import java.net.URI
import java.nio.charset.StandardCharsets
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Instant
import org.json.JSONObject

data class NwsHttpResponse(val statusCode: Int, val body: String)
fun interface NwsHttpTransport { suspend fun get(uri: URI): NwsHttpResponse }
interface WeatherCache {
    fun read(): WeatherCacheRecord?
    fun write(record: WeatherCacheRecord)
}
class WeatherRepositoryException(message: String, cause: Throwable? = null) : Exception(message, cause)

class NwsWeatherRepository(
    private val transport: NwsHttpTransport,
    private val cache: WeatherCache,
    private val clock: Clock = Clock.systemUTC(),
    private val dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
    private val maxResponseBytes: Int = 512 * 1024
) {
    suspend fun fetchWeather(location: GeoLocation = DEFAULT_LOCATION): WeatherSnapshot = refreshMutex.withLock {
        withContext(dispatcher) {
            try {
                val pointsUri = NwsWeatherEndpoints.pointsUri(location)
                ensureActive()
                val pointsResponse = validateResponse(transport.get(pointsUri), "points")
                val forecastUri = NwsWeatherEndpoints.parseForecastHourly(pointsResponse.body)
                val timeZoneId = parseTimeZone(pointsResponse.body)
                ensureActive()
                val forecastResponse = validateResponse(transport.get(forecastUri), "forecast")
                val forecast = NwsWeatherParser.parseHourly(forecastResponse.body)
                val gridUri = try { NwsGridEndpoints.parseForecastGrid(pointsResponse.body) } catch (_: Exception) { null }
                val fetchedAtIso = Instant.now(clock).toString()
                val record = WeatherCacheRecord(location, fetchedAtIso, forecastResponse.body, timeZoneId)
                ensureActive()
                ensureActive()
                val warning = try { cache.write(record); null }
                    catch (ce: CancellationException) { throw ce }
                    catch (_: Exception) { "Weather updated, but could not save offline cache" }
                WeatherSnapshot(location, forecast.periods, fetchedAtIso, WeatherDataSource.NETWORK, false, warning, timeZoneId, gridForecastUri = gridUri)
            } catch (ce: CancellationException) { throw ce }
            catch (uve: NwsUrlValidationException) { throw uve }
            catch (e: Exception) {
                val cached = loadCached(location)
                if (cached != null) return@withContext cached
                throw WeatherRepositoryException("Failed to fetch weather and no valid cache available", e)
            }
        }
    }

    suspend fun fetchGridForecast(gridUri: URI?, periods: List<NwsHourlyPeriod>): ForecastGridSnapshot? = refreshMutex.withLock {
        withContext(dispatcher) {
            try {
                ensureActive()
                val uri = gridUri ?: return@withContext null
                val response = validateResponse(transport.get(uri), "grid")
                ensureActive()
                NwsGridParser.parse(response.body, periods)
            } catch (ce: CancellationException) { throw ce }
            catch (_: Exception) { null }
        }
    }

    suspend fun loadCached(location: GeoLocation): WeatherSnapshot? = withContext(dispatcher) {
        try {
            ensureActive()
            val record = cache.read() ?: return@withContext null
            if (!PlaceIdentity.matches(record.location, location)) return@withContext null
            val forecast = NwsWeatherParser.parseHourly(record.hourlyForecastJson)
            WeatherSnapshot(location, forecast.periods, record.fetchedAtIso, WeatherDataSource.CACHE, true, "Using cached data", record.timeZoneId)
        } catch (ce: CancellationException) { throw ce }
        catch (_: Exception) { null }
    }

    private fun parseTimeZone(json: String): String? = try {
        val properties = JSONObject(json).optJSONObject("properties") ?: return null
        val raw = properties.opt("timeZone")
        (raw as? String)?.takeIf { it.isNotBlank() && runCatching { java.time.ZoneId.of(it) }.isSuccess }
    } catch (_: Exception) { null }

    private fun validateResponse(response: NwsHttpResponse, label: String): NwsHttpResponse {
        if (response.statusCode != 200) throw WeatherRepositoryException("$label request failed with status ${response.statusCode}")
        if (response.body.toByteArray(StandardCharsets.UTF_8).size > maxResponseBytes)
            throw WeatherRepositoryException("$label response exceeds maximum size")
        return response
    }

    companion object {
        private val refreshMutex = Mutex()
        val DEFAULT_LOCATION = GeoLocation(41.6005, -93.6091, "Des Moines, IA")
    }
}
