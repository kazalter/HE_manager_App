package com.hemanager.mobile.player.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.hemanager.mobile.ui.theme.HeColors

/** One input stream for taps and drags, with the same end points for touch and drawing. */
@Composable
fun PlayerSeekBar(
    progress: Float,
    buffered: Float,
    modifier: Modifier = Modifier,
    onScrubStart: () -> Unit,
    onScrubMove: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    onScrubCancel: () -> Unit,
    enabled: Boolean,
    onTrackPositioned: (Rect) -> Unit,
) {
    var preview by remember { mutableStateOf<Float?>(null) }
    val start by rememberUpdatedState(onScrubStart)
    val move by rememberUpdatedState(onScrubMove)
    val end by rememberUpdatedState(onScrubEnd)
    val cancel by rememberUpdatedState(onScrubCancel)
    val fraction = preview ?: progress.coerceIn(0f, 1f)
    val emphasis by animateFloatAsState(if (preview != null) 1f else 0f, label = "scrub")
    val inset = 9.dp
    val edgePx = with(LocalDensity.current) { inset.toPx() }
    Canvas(
        modifier.fillMaxWidth().height(48.dp)
            .onGloballyPositioned {
                val bounds = it.boundsInRoot()
                onTrackPositioned(bounds.copy(left = bounds.left + edgePx, right = bounds.right - edgePx))
            }
            .semantics {
                contentDescription = "视频进度"
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                if (enabled) setProgress { end(it.coerceIn(0f, 1f)); true } else disabled()
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val edge = inset.toPx()
                    val length = (size.width - 2 * edge).coerceAtLeast(1f)
                    fun value(x: Float) = ((x - edge) / length).coerceIn(0f, 1f)
                    down.consume()
                    start()
                    var committed = false
                    try {
                        preview = value(down.position.x)
                        move(value(down.position.x))
                        while (true) {
                            val event = awaitPointerEvent()
                            val touch = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (touch.isConsumed || event.changes.size > 1) break
                            touch.consume()
                            val next = value(touch.position.x)
                            if (!touch.pressed) {
                                committed = true
                                end(next)
                                break
                            }
                            preview = next
                            move(next)
                        }
                    } finally {
                        preview = null
                        if (!committed) cancel()
                    }
                }
            }
    ) {
        val edge = inset.toPx()
        val width = (size.width - 2 * edge).coerceAtLeast(1f)
        val origin = Offset(edge, center.y)
        val knob = Offset(edge + fraction * width, center.y)
        val thickness = (4 + 3 * emphasis).dp.toPx()
        fun track(color: Color, to: Float) {
            if (to > 0f) drawLine(color, origin, Offset(edge + to * width, center.y), thickness, StrokeCap.Round)
        }
        track(Color(0x38FFFFFF), 1f)
        track(Color(0x66FFFFFF), buffered.coerceIn(0f, 1f))
        track(HeColors.Yellow, fraction)
        if (enabled) {
            drawCircle(HeColors.Yellow.copy(alpha = 0.24f), (9 + emphasis * 5).dp.toPx(), knob)
            drawCircle(Color.White, (5 + emphasis * 3).dp.toPx(), knob)
        }
    }
}
