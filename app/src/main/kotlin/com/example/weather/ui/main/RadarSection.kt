package com.example.weather.ui.main

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.weather.data.GeoLocation
import com.example.weather.data.NwsRadarImage
import com.example.weather.data.NwsRadarRepository
import com.example.weather.data.NwsRadarUrls
import com.example.weather.ui.theme.WeatherTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI

/**
 * Hoisted radar loader so the local radar frame begins loading immediately on app open
 * (even before the user scrolls down to the radar card in LazyColumn) and stays cached
 * in memory while scrolling.
 */
@Stable
internal class RadarUiController {
    var frame by mutableIntStateOf(0)
    var data by mutableStateOf<NwsRadarImage?>(null)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var retryCounter by mutableIntStateOf(0)

    fun showOlderFrame() {
        frame = (frame + 1).coerceAtMost(9)
    }

    fun showNewerFrame() {
        frame = (frame - 1).coerceAtLeast(0)
    }

    fun showLatestFrame() {
        frame = 0
    }

    fun retry() {
        retryCounter++
    }
}

@Composable
internal fun rememberAutoLoadingRadarController(
    location: GeoLocation,
    autoLoad: Boolean = true
): RadarUiController {
    val controller = remember(location) { RadarUiController() }
    if (!autoLoad) return controller

    val owner = LocalLifecycleOwner.current
    var foreground by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    val repo = remember { NwsRadarRepository(::fetchRadarImage, ::fetchRadarPoints) }
    var requestId by remember { mutableLongStateOf(0L) }

    LaunchedEffect(foreground, location, controller.frame, controller.retryCounter) {
        val id = ++requestId
        repo.beginRequest(id)
        if (!foreground) return@LaunchedEffect
        controller.loading = true
        controller.error = null
        try {
            val result = repo.load(location, id, frame = controller.frame)
            if (id == requestId) controller.data = result
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (id == requestId) controller.error = "Radar unavailable. Tap retry."
        } finally {
            if (id == requestId) controller.loading = false
        }
    }

    return controller
}

@Composable
internal fun RadarSection(
    controller: RadarUiController,
    t: WeatherTokens
) {
    var fullScreenOpen by remember { mutableStateOf(false) }

    val image = controller.data
    val decodedBitmap by produceState<Result<ImageBitmap>?>(initialValue = null, key1 = image?.bytes) {
        value = if (image == null) null
        else withContext(Dispatchers.Default) { runCatching { decodeRadarImage(image.bytes) } }
    }

    val borderStroke = if (t.bg == Color(0xFF000000)) BorderStroke(1.dp, t.oledBorder) else BorderStroke(1.dp, t.line)
    Card(
        colors = CardDefaults.cardColors(containerColor = t.card),
        shape = RoundedCornerShape(20.dp),
        border = borderStroke,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                    Text(
                        text = "NWS PRECIPITATION RADAR",
                        color = t.muted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = if (controller.frame == 0) {
                            "Latest frame · ${image?.station ?: image?.region ?: "Local station"}"
                        } else {
                            "Frame ${10 - controller.frame}/10 · ${image?.station ?: image?.region ?: "Local station"}"
                        },
                        color = t.ink,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (decodedBitmap?.isSuccess == true) {
                    Text(
                        text = "Full screen ⤢",
                        color = t.accent,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { fullScreenOpen = true }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Large, edge-to-edge radar canvas (tappable for fullscreen pinch-to-zoom)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(t.nightSurface)
                    .border(1.dp, t.line, RoundedCornerShape(16.dp))
                    .clickable(enabled = decodedBitmap?.isSuccess == true) { fullScreenOpen = true }
                    .semantics { contentDescription = "Open full screen zoomable radar" },
                contentAlignment = Alignment.Center
            ) {
                val bitmap = decodedBitmap?.getOrNull()
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = "NWS precipitation radar for ${image?.station ?: image?.region}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                            .background(Color(0xB8000000), RoundedCornerShape(999.dp))
                            .border(1.dp, Color(0x40FFFFFF), RoundedCornerShape(999.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "Tap to zoom ⤢",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else if (decodedBitmap?.isFailure == true) {
                    Text(
                        text = "Radar image could not be displayed. Tap retry.",
                        color = t.muted,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(16.dp)
                    )
                } else if (controller.error != null) {
                    Text(
                        text = controller.error.orEmpty(),
                        color = t.muted,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(16.dp)
                    )
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(color = t.accent, modifier = Modifier.size(30.dp), strokeWidth = 2.5.dp)
                        Text("Loading local NWS radar…", color = t.muted, style = MaterialTheme.typography.bodySmall)
                    }
                }

                // Subtle loading overlay when switching frames over an already-loaded radar image
                if (controller.loading && bitmap != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .background(Color(0xB8000000), CircleShape)
                            .padding(7.dp)
                    ) {
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    }
                }
            }

            if (image != null) {
                val fetched = RadarTimeFormatter.format(java.time.Instant.ofEpochMilli(image.fetchedAtMillis))
                Text(
                    text = "Downloaded $fetched · ${image.station ?: image.region}",
                    color = t.muted,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (controller.frame > 0) {
                    TextButton(onClick = controller::showNewerFrame) { Text("Newer", color = t.accent) }
                }
                if (controller.frame < 9) {
                    Button(
                        onClick = controller::showOlderFrame,
                        colors = ButtonDefaults.buttonColors(containerColor = t.elevated, contentColor = t.ink),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Older frame") }
                }
                if (controller.frame > 0) {
                    TextButton(onClick = controller::showLatestFrame) { Text("Latest", color = t.accent) }
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = controller::retry) { Text("Retry", color = t.muted) }
            }

            Text(
                text = "Radar is informational; follow official NWS alerts for life-safety decisions.",
                color = t.muted,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }

    val fullScreenBitmap = decodedBitmap?.getOrNull()
    if (fullScreenOpen && fullScreenBitmap != null) {
        FullScreenZoomableRadarDialog(
            bitmap = fullScreenBitmap,
            stationLabel = image?.station ?: image?.region ?: "NWS Radar",
            frame = controller.frame,
            loading = controller.loading,
            onOlder = controller::showOlderFrame,
            onNewer = controller::showNewerFrame,
            onLatest = controller::showLatestFrame,
            onRetry = controller::retry,
            onDismiss = { fullScreenOpen = false },
            t = t
        )
    }
}

@Composable
private fun FullScreenZoomableRadarDialog(
    bitmap: ImageBitmap,
    stationLabel: String,
    frame: Int,
    loading: Boolean,
    onOlder: () -> Unit,
    onNewer: () -> Unit,
    onLatest: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    t: WeatherTokens
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Pinch-to-zoom, pan, and double-tap zoom canvas
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .onSizeChanged { viewportSize = it }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.2f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.6f
                                }
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, 5f)
                            val maxX = ((viewportSize.width * (newScale - 1f)) / 2f).coerceAtLeast(0f)
                            val maxY = ((viewportSize.height * (newScale - 1f)) / 2f).coerceAtLeast(0f)
                            val nextOffset = if (newScale <= 1.01f) {
                                Offset.Zero
                            } else {
                                Offset(
                                    x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                    y = (offset.y + pan.y).coerceIn(-maxY, maxY)
                                )
                            }
                            scale = newScale
                            offset = nextOffset
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    bitmap = bitmap,
                    contentDescription = "Full screen zoomable NWS radar for $stationLabel",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                )
            }

            // Top bar overlay: station info, zoom reset pill, and close button
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color(0xB8000000))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stationLabel,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (frame == 0) "Latest frame · Pinch or double-tap to zoom"
                        else "Frame ${10 - frame}/10 · Pinch or double-tap to zoom",
                        color = Color(0xFFB0B8C4),
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
                if (loading) {
                    CircularProgressIndicator(color = t.accent, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
                if (scale > 1.05f) {
                    TextButton(onClick = { scale = 1f; offset = Offset.Zero }) {
                        Text("Reset", color = t.accent)
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color(0xFF1C2026))
                        .border(1.dp, Color(0x40FFFFFF), CircleShape)
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text("Close", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            // Bottom frame scrubber controls
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color(0xCC000000))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (frame > 0) {
                    TextButton(onClick = onNewer) { Text("Newer", color = t.accent) }
                }
                if (frame < 9) {
                    Button(
                        onClick = onOlder,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1C2026), contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Older frame") }
                }
                if (frame > 0) {
                    TextButton(onClick = onLatest) { Text("Latest", color = t.accent) }
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onRetry) { Text("Retry", color = Color(0xFFB0B8C4)) }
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
        connection.setRequestProperty("User-Agent", "FreedomWeather/0.3 (NWS radar)")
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
        connection.setRequestProperty("User-Agent", "FreedomWeather/0.3 (NWS radar)")
        check(connection.responseCode == 200) { "Radar image request failed" }
        connection.inputStream.use { readBounded(it, 2 * 1024 * 1024) }
    } finally { connection.disconnect() }
}

private fun decodeRadarImage(bytes: ByteArray): ImageBitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    require(bounds.outWidth in 1..16384 && bounds.outHeight in 1..16384) { "Invalid radar image dimensions" }
    var sample = 1
    while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 2048) sample *= 2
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
