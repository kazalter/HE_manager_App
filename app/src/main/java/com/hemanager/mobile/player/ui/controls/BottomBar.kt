package com.hemanager.mobile.player.ui.controls

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hemanager.mobile.player.model.PlaybackMode
import com.hemanager.mobile.player.ui.PlayerSeekBar
import com.hemanager.mobile.player.ui.formatSpeed
import com.hemanager.mobile.ui.theme.HeColors
import java.util.Locale

@Composable
fun BottomControlBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    canSkipPrevious: Boolean,
    canSkipNext: Boolean,
    speed: Float,
    playbackMode: PlaybackMode,
    onTrackPositioned: (androidx.compose.ui.geometry.Rect) -> Unit,
    onScrubStart: () -> Unit,
    onScrubMove: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onCyclePlaybackMode: () -> Unit,
    onSpeedClick: () -> Unit,
    onAspectClick: () -> Unit,
    onTracksClick: () -> Unit,
    onScrubCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val buffered = if (durationMs > 0L) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    val shape = RoundedCornerShape(23.dp)
    BoxWithConstraints(
        modifier.widthIn(max = 960.dp).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xDE252534), Color(0xF012131C))), shape)
            .border(1.dp, HeColors.HairlineMid, shape)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        val minWidth = maxWidth
        val labels = maxWidth >= (350 + LocalDensity.current.fontScale * 218).dp
        val siblings = canSkipPrevious || canSkipNext
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Timecode(formatTime(positionMs), HeColors.Yellow)
                PlayerSeekBar(
                    progress = progress, buffered = buffered, modifier = Modifier.weight(1f),
                    onTrackPositioned = onTrackPositioned,
                    onScrubStart = onScrubStart, onScrubMove = onScrubMove, onScrubEnd = onScrubEnd,
                    onScrubCancel = onScrubCancel, enabled = durationMs > 0,
                )
                Timecode(if (durationMs > 0) formatTime(durationMs) else "--:--", Color(0xFFDFDFE7))
            }
            // Keep playlist navigation separate from sound, speed and picture settings.
            Row(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = minWidth),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Tool(playbackModeIcon(playbackMode), playbackMode.label, labels, onCyclePlaybackMode,
                        if (playbackMode == PlaybackMode.SEQUENCE) Color.White else HeColors.Yellow)
                    if (siblings) {
                        if (labels) Box(Modifier.padding(horizontal = 10.dp).size(1.dp, 18.dp).background(HeColors.HairlineHi))
                        IconButton(onClick = onSkipPrevious, enabled = canSkipPrevious) {
                            Icon(Icons.Rounded.SkipPrevious, "上一个",
                                tint = if (canSkipPrevious) Color.White else Color(0x56FFFFFF))
                        }
                        IconButton(onClick = onSkipNext, enabled = canSkipNext) {
                            Icon(Icons.Rounded.SkipNext, "下一个",
                                tint = if (canSkipNext) Color.White else Color(0x56FFFFFF))
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (labels) 10.dp else 0.dp)) {
                    Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(onClick = onSpeedClick)
                        .semantics { contentDescription = "播放速度" }, contentAlignment = Alignment.Center) {
                        Row(Modifier.background(Color(0x26C7B7FF), CircleShape)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (labels) Icon(Icons.Rounded.Speed, null, Modifier.size(18.dp), tint = HeColors.Yellow)
                            Text(formatSpeed(speed), color = HeColors.Yellow, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                    }
                    Tool(Icons.Rounded.AspectRatio, "画面比例", labels, onAspectClick)
                    Tool(Icons.Rounded.Tune, "字幕 / 音轨", labels, onTracksClick)
                }
            }
        }
    }
}

@Composable
private fun Tool(icon: ImageVector, label: String, showLabel: Boolean, onClick: () -> Unit, color: Color = Color.White) {
    Row(Modifier.clip(CircleShape).clickable(onClick = onClick).sizeIn(minWidth = 48.dp, minHeight = 48.dp)
        .padding(horizontal = if (showLabel) 10.dp else 0.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, label, Modifier.size(23.dp), tint = color)
        if (showLabel) {
            Spacer(Modifier.width(7.dp))
            Text(label, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun Timecode(value: String, color: Color) {
    Text(value, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        style = TextStyle(fontFeatureSettings = "tnum"), maxLines = 1)
}

private fun playbackModeIcon(mode: PlaybackMode): ImageVector = when (mode) {
    PlaybackMode.SEQUENCE -> Icons.Rounded.PlaylistPlay
    PlaybackMode.SINGLE -> Icons.Rounded.RepeatOne
    PlaybackMode.LIST -> Icons.Rounded.Repeat
    PlaybackMode.SHUFFLE -> Icons.Rounded.Shuffle
    PlaybackMode.END_PAUSE -> Icons.Rounded.PauseCircleOutline
}

private fun formatTime(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val total = ms / 1000L
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    return if (h > 0L) String.format(Locale.ROOT, "%02d:%02d:%02d", h, m, s)
    else String.format(Locale.ROOT, "%02d:%02d", m, s)
}
