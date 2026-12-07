package com.example.weather.ui.main

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.weather.data.GeoLocation
import com.example.weather.data.NwsRadarImage
import com.example.weather.data.NwsRadarRepository
import com.example.weather.data.NwsRadarUrls
import com.example.weather.ui.theme.WeatherTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI

@Composable
internal fun RadarSection(location: GeoLocation, t: WeatherTokens) {
  val owner = LocalLifecycleOwner.current
  var foreground by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
  DisposableEffect(owner) {
    val observer = LifecycleEventObserver { _, _ -> foreground = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
    owner.lifecycle.addObserver(observer)
    onDispose { owner.lifecycle.removeObserver(observer) }
  }
  val repo = remember { NwsRadarRepository(::fetchRadarImage, ::fetchRadarPoints) }
  var expanded by remember { mutableStateOf(false) }
  var frame by remember(location) { mutableStateOf(0) }
  var data by remember(location) { mutableStateOf<NwsRadarImage?>(null) }
  var loading by remember(location) { mutableStateOf(false) }
  var error by remember(location) { mutableStateOf<String?>(null) }
  var requestId by remember { mutableStateOf(0L) }
  var retry by remember { mutableStateOf(0) }
  LaunchedEffect(expanded, foreground, location, frame, retry) {
    val id = ++requestId
    repo.beginRequest(id)
    if (!expanded || !foreground) return@LaunchedEffect
    loading = true; error = null; data = null
    try {
      val result = repo.load(location, id, frame = frame)
      if (id == requestId) data = result
    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
    catch (e: Exception) { if (id == requestId) error = "Radar unavailable. Tap retry." }
    finally { if (id == requestId) loading = false }
  }
  val borderStroke = if (t.bg == Color(0xFF000000)) BorderStroke(1.dp, t.oledBorder) else BorderStroke(1.dp, t.line)
  Card(
    colors = CardDefaults.cardColors(containerColor = t.card),
    shape = RoundedCornerShape(20.dp),
    border = borderStroke,
    modifier = Modifier.fillMaxWidth()
  ) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(12.dp))
          .clickable { expanded = !expanded }
          .semantics { contentDescription = if (expanded) "Collapse radar section" else "Expand radar section" }
          .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = "NWS PRECIPITATION RADAR",
            color = t.muted,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp
          )
          Text(
            text = if (expanded) "Live static ridge loop · 10 frames" else "Tap to load local radar frame",
            color = t.ink,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
          )
        }
        Text(
          text = if (expanded) "Hide ▲" else "Open ▼",
          color = t.accent,
          style = MaterialTheme.typography.labelMedium,
          fontWeight = FontWeight.SemiBold
        )
      }
      if (expanded) {
        Text(
          text = if (frame == 0) "Latest radar frame · static image" else "Older radar frame ${10 - frame}/10 · static image",
          color = t.muted,
          style = MaterialTheme.typography.labelSmall
        )
        if (loading) {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 160.dp)
              .clip(RoundedCornerShape(14.dp))
              .background(t.elevated),
            contentAlignment = Alignment.Center
          ) {
            CircularProgressIndicator(color = t.accent, modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
          }
        }
        data?.let { image ->
          val bitmap by produceState<Result<androidx.compose.ui.graphics.ImageBitmap>?>(initialValue = null, key1 = image.bytes) {
            value = withContext(Dispatchers.Default) { runCatching { decodeRadarImage(image.bytes) } }
          }
          bitmap?.onSuccess {
            Image(
              bitmap = it,
              contentDescription = "NWS precipitation radar for ${image.station ?: image.region}",
              contentScale = ContentScale.Fit,
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 140.dp, max = 280.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(t.nightSurface)
            )
          }
          bitmap?.onFailure { Text("Radar image could not be displayed. Tap retry.", color = t.muted, style = MaterialTheme.typography.bodySmall) }
          val fetched = RadarTimeFormatter.format(java.time.Instant.ofEpochMilli(image.fetchedAtMillis))
          Text("Downloaded $fetched · ${image.station ?: image.region}", color = t.muted, style = MaterialTheme.typography.labelSmall)
        }
        error?.let { Text(it, color = t.muted, style = MaterialTheme.typography.bodySmall) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          if (frame > 0) TextButton(onClick = { frame = (frame - 1).coerceAtLeast(0) }) { Text("Newer", color = t.accent) }
          if (frame < 9) Button(
            onClick = { frame = (frame + 1).coerceAtMost(9) },
            colors = ButtonDefaults.buttonColors(containerColor = t.elevated, contentColor = t.ink),
            shape = RoundedCornerShape(12.dp)
          ) { Text("Older frame") }
          if (frame > 0) TextButton(onClick = { frame = 0 }) { Text("Latest", color = t.accent) }
          TextButton(onClick = { retry++ }) { Text("Retry", color = t.muted) }
        }
        Text("Radar is informational; follow official NWS alerts for life-safety decisions.", color = t.muted, style = MaterialTheme.typography.labelSmall)
      }
    }
  }
}

private val RadarTimeFormatter: java.time.format.DateTimeFormatter =
  java.time.format.DateTimeFormatter.ofPattern("MMM d, h:mm a").withZone(java.time.ZoneId.systemDefault())

private suspend fun fetchRadarPoints(uri: URI): String = withContext(Dispatchers.IO) {
  require(uri.scheme == "https" && uri.host == "api.weather.gov" && uri.path.startsWith("/points/"))
  val connection = uri.toURL().openConnection() as HttpURLConnection
  try {
    connection.instanceFollowRedirects = false; connection.connectTimeout = 8_000; connection.readTimeout = 10_000
    connection.setRequestProperty("User-Agent", "WeatherApp/1.0 (NWS radar)")
    connection.setRequestProperty("Accept", "application/geo+json")
    check(connection.responseCode == 200) { "NWS points request failed" }
    val bytes = connection.inputStream.use { readBounded(it, 512 * 1024) }
    bytes.toString(Charsets.UTF_8)
  } finally { connection.disconnect() }
}

private suspend fun fetchRadarImage(uri: URI): ByteArray = withContext(Dispatchers.IO) {
  require(NwsRadarUrls.validateImageUri(uri)) { "Untrusted radar URI" }
  val connection = uri.toURL().openConnection() as HttpURLConnection
  try {
    connection.instanceFollowRedirects = false; connection.connectTimeout = 8_000; connection.readTimeout = 10_000
    connection.setRequestProperty("User-Agent", "WeatherApp/1.0 (NWS radar)")
    check(connection.responseCode == 200) { "Radar image request failed" }
    connection.inputStream.use { readBounded(it, 2 * 1024 * 1024) }
  } finally { connection.disconnect() }
}

private fun decodeRadarImage(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap {
  val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
  BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
  require(bounds.outWidth in 1..16384 && bounds.outHeight in 1..16384) { "Invalid radar image dimensions" }
  var sample = 1
  while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
  val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    ?: throw IllegalArgumentException("Invalid radar image")
  return bitmap.asImageBitmap()
}

internal fun readBounded(input: java.io.InputStream, limit: Int): ByteArray {
  val output = java.io.ByteArrayOutputStream()
  val buffer = ByteArray(8192)
  var total = 0
  while (true) {
    val count = input.read(buffer)
    if (count < 0) break
    total += count
    check(total <= limit) { "Response too large" }
    output.write(buffer, 0, count)
  }
  return output.toByteArray()
}
