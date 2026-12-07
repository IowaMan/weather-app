package com.example.weather.data

import java.io.File
import java.io.IOException
import org.json.JSONObject

/** File-backed single-record cache. Writes replace the prior record atomically. */
class PersistentWeatherCache(private val file: File) : WeatherCache {
    override fun read(): WeatherCacheRecord? {
        if (!file.isFile) return null
        return try {
            val json = JSONObject(file.readText(Charsets.UTF_8))
            val location = json.getJSONObject("location")
            val timezone = when (val raw = json.opt("timeZoneId")) {
                null, JSONObject.NULL -> null
                is String -> raw.takeIf { it.isNotBlank() }
                else -> null
            }
            WeatherCacheRecord(
                GeoLocation(location.getDouble("latitude"), location.getDouble("longitude"), location.optString("name").ifEmpty { null }),
                json.getString("fetchedAtIso"),
                json.getString("hourlyForecastJson"),
                timezone
            )
        } catch (_: Exception) { null }
    }

    override fun write(record: WeatherCacheRecord) {
        val parent = file.absoluteFile.parentFile ?: throw IOException("Cache has no parent directory")
        if (!parent.exists() && !parent.mkdirs()) throw IOException("Cannot create cache directory")
        val temp = File.createTempFile(file.name + ".", ".tmp", parent)
        try {
            val location = JSONObject().put("latitude", record.location.latitude).put("longitude", record.location.longitude)
            record.location.name?.let { location.put("name", it) }
            val json = JSONObject().put("location", location).put("fetchedAtIso", record.fetchedAtIso)
                .put("hourlyForecastJson", record.hourlyForecastJson)
            record.timeZoneId?.let { json.put("timeZoneId", it) }
            temp.writeText(json.toString(), Charsets.UTF_8)
            try {
                java.nio.file.Files.move(temp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(temp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        } finally { temp.delete() }
    }
}
