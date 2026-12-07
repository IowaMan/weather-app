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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import kotlin.math.roundToInt

internal const val RADAR_FRAME_COUNT = 10
internal const val RADAR_MAX_FRAME = RADAR_FRAME_COUNT - 1

/** Maps NWS frame index (0 = latest, 9 = oldest) to left-to-right slider position (0 = oldest, 9 = latest). */
internal fun radarSliderPosFromFrame(frame: Int): Int =
    RADAR_MAX_FRAME - frame.coerceIn(0, RADAR_MAX_FRAME)

/** Maps left-to-right slider position (0 = oldest, 9 = latest) to NWS frame index (9 = oldest, 0 = latest). */
internal fun radarFrameFromSliderPos(pos: Int): Int =
    RADAR_MAX_FRAME - pos.coerceIn(0, RADAR_MAX_FRAME)

/** Human-readable badge label for an NWS radar frame index. */
internal fun radarFrameBadgeLabel(frame: Int): String {
    val clamped = frame.coerceIn(0, RADAR_MAX_FRAME)
    return if (clamped == 0) "Latest" else "${RADAR_FRAME_COUNT - clamped}/$RADAR_FRAME_COUNT"
}

/**
 * Hoisted radar loader so the local radar frame begins loading immediately on app open
 * (even before the user scrolls down to the radar card in LazyColumn) and caches viewed
 * frames in memory for instant timeline scrubbing.
 */
@Stable
internal class RadarUiController {
    var frame by mutableIntStateOf(0)
    var data by mutableStateOf<NwsRadarImage?>(null)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var retryCounter by mutableIntStateOf(0)

    private val frameCache = LinkedHashMap<Int, NwsRadarImage>(RADAR_FRAME_COUNT)

    fun cachedFrame(targetFrame: Int): NwsRadarImage? = frameCache[targetFrame.coerceIn(0, RADAR_MAX_FRAME)]

    fun cacheAndShow(targetFrame: Int, image: NwsRadarImage) {
        val clamped = targetFrame.coerceIn(0, RADAR_MAX_FRAME)
        frameCache[clamped] = image
        if (frame == clamped) {
            data = image
        }
    }

    fun selectFrame(newFrame: Int) {
        val clamped = newFrame.coerceIn(0, RADAR_MAX_FRAME)
        frame = clamped
        frameCache[clamped]?.let { cached ->
            data = cached
            error = null
        }
    }

    fun previewCachedFrame(targetFrame: Int) {
        frameCache[targetFrame.coerceIn(0, RADAR_MAX_FRAME)]?.let { cached ->
            data = cached
            error = null
        }
    }

    fun showOlderFrame() = selectFrame(frame + 1)

    fun showNewerFrame() = selectFrame(frame - 1)

    fun showLatestFrame() = selectFrame(0)

    fun retry() {
        frameCache.remove(frame)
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
    var lastFetchedRetryCounter by remember(location) { mutableIntStateOf(0) }

    LaunchedEffect(foreground, location, controller.frame, controller.retryCounter) {
        val id = ++requestId
        repo.beginRequest(id)
        if (!foreground) return@LaunchedEffect

        val isForceRetry = controller.retryCounter != lastFetchedRetryCounter
        val targetFrame = controller.frame
        if (!isForceRetry) {
            val cached = controller.cachedFrame(targetFrame)
            if (cached != null) {
                controller.data = cached
                controller.error = null
                controller.loading = false
                return@LaunchedEffect
            }
        } else {
            lastFetchedRetryCounter = controller.retryCounter
        }

        controller.loading = true
        controller.error = null
        try {
            val result = repo.load(location, id, frame = targetFrame)
            if (id == requestId) controller.cacheAndShow(targetFrame, result)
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

            RadarScrubberBar(
                frame = controller.frame,
                onSelectFrame = controller::selectFrame,
                onPreviewCachedFrame = controller::previewCachedFrame,
                onRetry = controller::retry,
                t = t,
                darkOverlay = false
            )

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
            onSelectFrame = controller::selectFrame,
            onPreviewCachedFrame = controller::previewCachedFrame,
            onRetry = controller::retry,
            onDismiss = { fullScreenOpen = false },
            t = t
        )
    }
}

@Composable
private fun RadarScrubberBar(
    frame: Int,
    onSelectFrame: (Int) -> Unit,
    onPreviewCachedFrame: (Int) -> Unit,
    onRetry: () -> Unit,
    t: WeatherTokens,
    darkOverlay: Boolean
) {
    val committedPos = radarSliderPosFromFrame(frame)
    var sliderPos by remember(frame) { mutableFloatStateOf(committedPos.toFloat()) }
    val activePos = sliderPos.roundToInt().coerceIn(0, RADAR_MAX_FRAME)
    val activeFrame = radarFrameFromSliderPos(activePos)
    val badgeText = radarFrameBadgeLabel(activeFrame)

    val inkColor = if (darkOverlay) Color.White else t.ink
    val mutedColor = if (darkOverlay) Color(0xFFB0B8C4) else t.muted
    val pillBg = if (darkOverlay) Color(0xFF1C2026) else t.elevated
    val pillBorder = if (darkOverlay) Color(0x40FFFFFF) else t.line
    val accentColor = if (darkOverlay) Color(0xFF8AB4F8) else t.accent

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val canStepOlder = activePos > 0
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(pillBg, RoundedCornerShape(10.dp))
                    .border(1.dp, pillBorder, RoundedCornerShape(10.dp))
                    .clickable(enabled = canStepOlder) {
                        val nextPos = (activePos - 1).coerceAtLeast(0)
                        sliderPos = nextPos.toFloat()
                        onSelectFrame(radarFrameFromSliderPos(nextPos))
                    }
                    .semantics { contentDescription = "Older radar frame" },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "◀",
                    fontSize = 12.sp,
                    color = if (canStepOlder) inkColor else mutedColor.copy(alpha = 0.4f)
                )
            }

            Slider(
                value = sliderPos,
                onValueChange = { raw ->
                    sliderPos = raw
                    onPreviewCachedFrame(radarFrameFromSliderPos(raw.roundToInt()))
                },
                onValueChangeFinished = {
                    val snappedPos = sliderPos.roundToInt().coerceIn(0, RADAR_MAX_FRAME)
                    sliderPos = snappedPos.toFloat()
                    onSelectFrame(radarFrameFromSliderPos(snappedPos))
                },
                valueRange = 0f..RADAR_MAX_FRAME.toFloat(),
                steps = RADAR_FRAME_COUNT - 2,
                colors = SliderDefaults.colors(
                    thumbColor = accentColor,
                    activeTrackColor = accentColor,
                    inactiveTrackColor = mutedColor.copy(alpha = 0.28f),
                    activeTickColor = Color.Transparent,
                    inactiveTickColor = mutedColor.copy(alpha = 0.45f)
                ),
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = "Radar frame timeline from oldest to latest" }
            )

            val canStepNewer = activePos < RADAR_MAX_FRAME
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(pillBg, RoundedCornerShape(10.dp))
                    .border(1.dp, pillBorder, RoundedCornerShape(10.dp))
                    .clickable(enabled = canStepNewer) {
                        val nextPos = (activePos + 1).coerceAtMost(RADAR_MAX_FRAME)
                        sliderPos = nextPos.toFloat()
                        onSelectFrame(radarFrameFromSliderPos(nextPos))
                    }
                    .semantics { contentDescription = "Newer radar frame" },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "▶",
                    fontSize = 12.sp,
                    color = if (canStepNewer) inkColor else mutedColor.copy(alpha = 0.4f)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Oldest (1/10)",
                fontSize = 11.sp,
                color = mutedColor
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (activeFrame == 0) accentColor.copy(alpha = 0.18f) else pillBg, RoundedCornerShape(999.dp))
                    .border(1.dp, if (activeFrame == 0) accentColor.copy(alpha = 0.55f) else pillBorder, RoundedCornerShape(999.dp))
                    .clickable(enabled = activeFrame != 0) {
                        sliderPos = RADAR_MAX_FRAME.toFloat()
                        onSelectFrame(0)
                    }
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                Text(
                    text = if (activeFrame == 0) "Latest (10/10)" else "$badgeText · Tap for latest",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (activeFrame == 0) accentColor else inkColor
                )
            }
            Text(
                text = "Retry",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = mutedColor,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }
    }
}

@Composable
private fun FullScreenZoomableRadarDialog(
    bitmap: ImageBitmap,
    stationLabel: String,
    frame: Int,
    loading: Boolean,
    onSelectFrame: (Int) -> Unit,
    onPreviewCachedFrame: (Int) -> Unit,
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

            // Bottom draggable frame scrubber controls
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color(0xD9000000))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                RadarScrubberBar(
                    frame = frame,
                    onSelectFrame = onSelectFrame,
                    onPreviewCachedFrame = onPreviewCachedFrame,
                    onRetry = onRetry,
                    t = t,
                    darkOverlay = true
                )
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
