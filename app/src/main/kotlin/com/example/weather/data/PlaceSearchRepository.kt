package com.example.weather.data

import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A US location returned by Open-Meteo geocoding. */
data class PlaceSearchResult(val location: GeoLocation, val admin1: String?, val countryCode: String?)

/** Parses only valid US geocoding hits; malformed payloads are surfaced to the caller. */
object PlaceSearchParser {
    fun parse(json: String): List<PlaceSearchResult> {
        val root = try { JSONObject(json) } catch (e: JSONException) {
            throw IOException("Malformed geocoding response", e)
        }
        if (!root.has("results") || root.isNull("results")) return emptyList()
        val results = try { root.getJSONArray("results") } catch (e: JSONException) {
            throw IOException("Malformed geocoding results", e)
        }
        return buildList {
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                if (item.optString("country_code") != "US") continue
                val name = item.optString("name").trim()
                val lat = item.number("latitude") ?: continue
                val lon = item.number("longitude") ?: continue
                if (name.isEmpty() || !lat.isFinite() || lat !in -90.0..90.0 || !lon.isFinite() || lon !in -180.0..180.0) continue
                val state = item.optString("admin1").trim().takeIf(String::isNotEmpty)
                // Open-Meteo returns many postal codes for a city, not necessarily the query ZIP.
                // Do not display the first one as though it identifies the selected result.
                val display = listOfNotNull(name, state).joinToString(", ")
                add(PlaceSearchResult(GeoLocation(lat, lon, display), state, "US"))
            }
        }
    }

    private fun JSONObject.number(key: String): Double? {
        val value = opt(key)
        return when (value) {
            is Number -> value.toDouble()
            is String -> value.toDoubleOrNull()
            else -> null
        }
    }
}

fun interface PlaceSearchRepository { suspend fun search(query: String): List<PlaceSearchResult> }

class OpenMeteoPlaceSearchRepository(
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val connectionFactory: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }
) : PlaceSearchRepository {
    override suspend fun search(query: String): List<PlaceSearchResult> = withContext(dispatcher) {
        currentCoroutineContext().ensureActive()
        val normalized = query.trim()
        require(normalized.length >= 2) { "Enter a city or ZIP code" }
        val url = URL("https://geocoding-api.open-meteo.com/v1/search?name=${URLEncoder.encode(normalized, "UTF-8")}&count=10&language=en&format=json")
        val connection = connectionFactory(url)
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.requestMethod = "GET"
            if (connection.responseCode !in 200..299) throw IOException("Place search failed (HTTP ${connection.responseCode})")
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            currentCoroutineContext().ensureActive()
            PlaceSearchParser.parse(body)
        } finally { connection.disconnect() }
    }
}

object PlaceIdentity {
    /** Cache/widget identity includes label as well as coordinates to prevent relabelling old data. */
    fun matches(cached: GeoLocation, selected: GeoLocation): Boolean =
        cached.latitude == selected.latitude && cached.longitude == selected.longitude && cached.name == selected.name
}

/** Persists both active and saved manual places across process death. */
object SelectedPlaceStore {
    private const val PREFS = "weather_places"
    private const val ACTIVE = "active"
    private const val SAVED = "saved"
    fun selected(context: Context): GeoLocation = decode(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ACTIVE, null))
        ?: NwsWeatherRepository.DEFAULT_LOCATION
    fun saved(context: Context): List<GeoLocation> = PlacePersistenceCodec.decodeList(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(SAVED, null))
    fun select(context: Context, place: GeoLocation) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val places = (PlacePersistenceCodec.decodeList(prefs.getString(SAVED, null)).filterNot { same(it, place) } + place).takeLast(20)
        prefs.edit().putString(ACTIVE, encode(place)).putString(SAVED, PlacePersistenceCodec.encodeList(places)).apply()
    }
    fun restoreDefault(context: Context) { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(ACTIVE).apply() }
    private fun same(a: GeoLocation, b: GeoLocation) = PlaceIdentity.matches(a, b)
    private fun encode(p: GeoLocation) = PlacePersistenceCodec.encode(p)
    private fun decode(s: String?): GeoLocation? = PlacePersistenceCodec.decode(s)
}

/** Small JSON codec kept independent of Android preferences for serialization tests. */
object PlacePersistenceCodec {
    fun encode(place: GeoLocation): String = JSONObject().put("latitude", place.latitude).put("longitude", place.longitude).put("name", place.name).toString()
    fun decode(json: String?): GeoLocation? = try {
        if (json == null) null else JSONObject(json).let {
            val lat = it.getDouble("latitude"); val lon = it.getDouble("longitude")
            val name = it.optString("name").takeIf(String::isNotBlank)
            if (!lat.isFinite() || lat !in -90.0..90.0 || !lon.isFinite() || lon !in -180.0..180.0 || name == null) null
            else GeoLocation(lat, lon, name)
        }
    } catch (_: Exception) { null }
    fun encodeList(places: List<GeoLocation>): String = JSONArray().also { array -> places.forEach { array.put(JSONObject(encode(it))) } }.toString()
    fun decodeList(json: String?): List<GeoLocation> = try {
        val array = JSONArray(json ?: "[]")
        (0 until array.length()).mapNotNull { decode(array.optJSONObject(it)?.toString()) }
    } catch (_: Exception) { emptyList() }
}
