package com.example.weather.data

import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Instant
import java.time.OffsetDateTime
import java.time.Duration
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

 data class NwsAlert(
    val id: String,
    val severity: String?,
    val headline: String?,
    val description: String?,
    val effective: String?,
    val expires: String?,
    val uri: String?,
    val expiryVerified: Boolean = true
)

data class AlertsSnapshot(
    val alerts: List<NwsAlert>,
    val fetchedAtIso: String?,
    val isStale: Boolean,
    val unavailable: Boolean = false,
    val isPartial: Boolean = false
)

data class AlertsCacheRecord(val latitude: Double, val longitude: Double, val fetchedAtIso: String, val payload: String)

interface AlertsCache {
    fun read(): AlertsCacheRecord?
    fun write(record: AlertsCacheRecord)
}

class PersistentAlertsCache(private val file: File) : AlertsCache {
    override fun read(): AlertsCacheRecord? = try {
        if (!file.isFile) null else JSONObject(file.readText(Charsets.UTF_8)).let {
            AlertsCacheRecord(it.getDouble("latitude"), it.getDouble("longitude"), it.getString("fetchedAtIso"), it.getString("payload"))
        }
    } catch (_: Exception) { null }

    override fun write(record: AlertsCacheRecord) {
        val parent = file.absoluteFile.parentFile ?: throw IOException("Cache has no parent")
        if (!parent.exists() && !parent.mkdirs()) throw IOException("Cannot create cache directory")
        val tmp = File.createTempFile(file.name, ".tmp", parent)
        try {
            tmp.writeText(JSONObject().put("latitude", record.latitude).put("longitude", record.longitude)
                .put("fetchedAtIso", record.fetchedAtIso).put("payload", record.payload).toString(), Charsets.UTF_8)
            try { java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING) }
            catch (_: java.nio.file.AtomicMoveNotSupportedException) { java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING) }
        } finally { tmp.delete() }
    }
}

object NwsAlertsParser {
    data class ParseResult(val alerts: List<NwsAlert>, val isPartial: Boolean, val expiredCount: Int)

    fun parse(json: String, now: Instant): List<NwsAlert> = parseDetailed(json, now).alerts

    fun parseDetailed(json: String, now: Instant): ParseResult {
        val features = JSONObject(json).optJSONArray("features") ?: throw IllegalArgumentException("Missing alerts features")
        val alerts = mutableListOf<NwsAlert>()
        var partial = false
        var expiredCount = 0
        for (i in 0 until features.length()) {
            try {
                val feature = features.optJSONObject(i) ?: throw IllegalArgumentException("Invalid alert feature")
                val props = feature.optJSONObject("properties") ?: throw IllegalArgumentException("Missing alert properties")
                fun nullableString(key: String): String? {
                    if (!props.has(key) || props.isNull(key)) return null
                    return props.get(key) as? String ?: throw IllegalArgumentException("Invalid alert $key")
                }
                val expires = nullableString("expires")
                val expiryInstant = expires?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }
                val expiryVerified = expiryInstant != null
                if (!expiryVerified) partial = true
                if (expiryInstant != null && !expiryInstant.isAfter(now)) {
                    expiredCount++
                    continue
                }
                val rawId = feature.optString("id", "")
                val id = rawId.takeIf { it.isNotBlank() } ?: "alert-$i"
                alerts += NwsAlert(id, nullableString("severity"), nullableString("headline"), nullableString("description"),
                    nullableString("effective"), expires, rawId.takeIf { it.startsWith("https://") }, expiryVerified)
            } catch (_: Exception) {
                partial = true
            }
        }
        return ParseResult(alerts, partial, expiredCount)
    }
}

class NwsAlertsRepository(
    private val transport: NwsHttpTransport,
    private val cache: AlertsCache,
    private val clock: Clock = Clock.systemUTC(),
    private val maxResponseBytes: Int = 512 * 1024,
    private val dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
    private val maxCacheAge: Duration = Duration.ofMinutes(30)
) {
    suspend fun fetch(location: GeoLocation): AlertsSnapshot = withContext(dispatcher) {
        try {
            val response = transport.get(NwsWeatherEndpoints.alertsUri(location))
            if (response.statusCode != 200) throw IOException("Alerts request failed with status ${response.statusCode}")
            if (response.body.toByteArray(StandardCharsets.UTF_8).size > maxResponseBytes) throw IOException("Alerts response too large")
            val now = Instant.now(clock)
            val parsed = NwsAlertsParser.parseDetailed(response.body, now)
            val fetchedAt = now.toString()
            try { cache.write(AlertsCacheRecord(location.latitude, location.longitude, fetchedAt, response.body)) }
            catch (ce: CancellationException) { throw ce }
            catch (_: Exception) { }
            AlertsSnapshot(parsed.alerts, fetchedAt, false, isPartial = parsed.isPartial)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            val cached = runCatching { cache.read() }.getOrNull()
            if (cached != null && cached.latitude == location.latitude && cached.longitude == location.longitude) {
                val now = Instant.now(clock)
                val fetchedAt = runCatching { OffsetDateTime.parse(cached.fetchedAtIso).toInstant() }.getOrNull()
                if (fetchedAt != null && !fetchedAt.isAfter(now) && Duration.between(fetchedAt, now) <= maxCacheAge) {
                    val stale = runCatching { NwsAlertsParser.parseDetailed(cached.payload, now) }.getOrNull()
                    if (stale != null && !(stale.alerts.isEmpty() && stale.expiredCount > 0))
                        return@withContext AlertsSnapshot(stale.alerts, cached.fetchedAtIso, true, isPartial = stale.isPartial)
                }
            }
            AlertsSnapshot(emptyList(), null, false, unavailable = true)
        }
    }
}
