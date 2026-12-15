package com.hemanager.mobile.player.ui

import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hemanager.mobile.player.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ScrubPreview(
    source: TimelinePreview, cover: String, active: Boolean, position: Long, duration: Long,
    track: androidx.compose.ui.geometry.Rect,
) {
    // Preload only the small index. Keep the most recent compressed sheet across gestures.
    val cues by produceState(emptyList<PreviewCue>(), source, cover) {
        value = withContext(Dispatchers.IO) { source.index(cover) }
    }
    var cached by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
    if (!active || duration <= 0L || track.isEmpty) return
    val cue = cues.atPosition(position)
    LaunchedEffect(cue?.sheet) {
        if (cue != null && cached?.first != cue.sheet) {
            source.sheet(cue)?.let { cached = cue.sheet to it }
        }
    }
    val bytes = cached?.takeIf { it.first == cue?.sheet }?.second
    // Keep the last decoded tile visible while a new crop from this sheet is pending.
    val image = key(cue?.sheet, bytes) {
        produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, cue) {
            if (cue != null && bytes != null) {
                val next = withContext(Dispatchers.Default) { decodePreview(bytes, cue)?.asImageBitmap() }
                value = next
            }
        }.value
    }
    // Canvas coordinates already include the time labels and the track's end insets.
    var origin by remember { mutableStateOf<Offset?>(null) }
    val fraction = (position.toFloat() / duration).coerceIn(0f, 1f)
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 6.dp)
        .onGloballyPositioned { origin = it.positionInRoot() }) {
        val local = origin ?: return@BoxWithConstraints
        val anchorX = track.left + track.width * fraction - local.x
        val anchorY = track.center.y - local.y
        val room = with(LocalDensity.current) { anchorY.toDp() }
        val imageHeight = (room - 54.dp).coerceIn(0.dp, 112.dp)
        Column(
            Modifier.layout { measurable, constraints ->
                val bubble = measurable.measure(constraints)
                val left = previewLeft(anchorX, bubble.width, constraints.maxWidth)
                val top = (anchorY - 22.dp.toPx() - bubble.height).roundToInt().coerceAtLeast(0)
                layout(constraints.maxWidth, constraints.maxHeight) { bubble.place(left, top) }
            }.clip(RoundedCornerShape(12.dp)).background(Color(0xEB111318)).padding(3.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Reserve the tile bounds even between sheets so the timestamp never jumps.
            if (cue != null && imageHeight >= 32.dp) {
                Box(Modifier.widthIn(max = 152.dp).heightIn(max = imageHeight)
                    .aspectRatio(cue.width.toFloat() / cue.height).clip(RoundedCornerShape(9.dp))) {
                    if (image != null) Image(image, "进度预览", Modifier.fillMaxSize())
                }
            }
            Text(formatPreviewTime(position), modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                color = Color.White, fontSize = 13.sp, maxLines = 1)
        }
    }
}

internal fun previewLeft(anchor: Float, width: Int, available: Int): Int =
    (anchor - width / 2f).roundToInt().coerceIn(0, (available - width).coerceAtLeast(0))

@Suppress("DEPRECATION")
internal fun decodePreview(bytes: ByteArray, frame: PreviewCue): android.graphics.Bitmap? {
    return try {
        val decoder = BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false) ?: return null
        try {
            val rect = Rect(frame.x, frame.y, frame.x + frame.width, frame.y + frame.height)
            if (rect.right > decoder.width || rect.bottom > decoder.height) null
            else decoder.decodeRegion(rect, null)
        } finally {
            decoder.recycle()
        }
    } catch (_: java.io.IOException) { null }
      catch (_: IllegalArgumentException) { null }
}
