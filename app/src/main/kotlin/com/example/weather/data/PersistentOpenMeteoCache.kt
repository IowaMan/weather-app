package com.example.weather.data

import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Lightweight file-backed cache for Open-Meteo AQI & UV snapshots so cold starts
 * and home screen widgets render air quality immediately with zero extra network wakeups.
 */
data class CachedOpenMeteoRecord(
    val location: GeoLocation,
    val fetchedAtIso: String,
    val rawAirQualityJson: String
)

class PersistentOpenMeteoCache(private val file: File) {

    fun read(expectedLocation: GeoLocation): OpenMeteoSnapshot? {
        if (!file.isFile) return null
        return try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val locObj = root.getJSONObject("location")
            val cachedLocation = GeoLocation(
                latitude = locObj.getDouble("latitude"),
                longitude = locObj.getDouble("longitude"),
                name = locObj.optString("name").ifEmpty { null }
            )
            if (!PlaceIdentity.matches(cachedLocation, expectedLocation)) return null
            val fetchedAtIso = root.getString("fetchedAtIso")
            val rawAir = root.getString("rawAirQualityJson")
            val readings = OpenMeteoParser.parseAirQuality(rawAir)
            val (uvTime, uvVal) = OpenMeteoParser.parseUv(rawAir)
            val airValues = listOf(
                readings.usAqi, readings.pm25, readings.pm10, readings.ozone,
                readings.nitrogenDioxide, readings.sulphurDioxide, readings.carbonMonoxide
            )
            val airFeature = if (airValues.all { it == null }) {
                AirQualityFeature(readings, FeatureFreshness.UNAVAILABLE, fetchedAtIso, null)
            } else {
                AirQualityFeature(readings, FeatureFreshness.STALE, fetchedAtIso, null)
            }
            val uvFeature = if (uvVal != null) {
                UvFeature(uvVal, uvTime, FeatureFreshness.STALE, fetchedAtIso, null)
            } else {
                UvFeature(null, uvTime, FeatureFreshness.UNAVAILABLE, fetchedAtIso, null)
            }
            OpenMeteoSnapshot(
                airQuality = airFeature,
                uv = uvFeature,
                precipitation = PrecipitationFeature(emptyList(), FeatureFreshness.UNAVAILABLE, fetchedAtIso, null, null)
            )
        } catch (_: Exception) {
            null
        }
    }

    fun write(location: GeoLocation, fetchedAtIso: String, rawAirQualityJson: String) {
        val parent = file.absoluteFile.parentFile ?: throw IOException("Cache has no parent directory")
        if (!parent.exists() && !parent.mkdirs()) throw IOException("Cannot create cache directory")
        val temp = File.createTempFile(file.name + ".", ".tmp", parent)
        try {
            val locObj = JSONObject()
                .put("latitude", location.latitude)
                .put("longitude", location.longitude)
            location.name?.let { locObj.put("name", it) }
            val root = JSONObject()
                .put("location", locObj)
                .put("fetchedAtIso", fetchedAtIso)
                .put("rawAirQualityJson", rawAirQualityJson)
            temp.writeText(root.toString(), Charsets.UTF_8)
            try {
                java.nio.file.Files.move(
                    temp.toPath(),
                    file.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(
                    temp.toPath(),
                    file.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
        } finally {
            temp.delete()
        }
    }
}
