package com.hemanager.mobile.player.ui.controls

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.hemanager.mobile.player.model.PlayerStatus
import com.hemanager.mobile.ui.theme.HeColors

@Composable
fun CenterControls(
    status: PlayerStatus,
    isPlaying: Boolean,
    loading: Boolean,
    onRewind: () -> Unit,
    onTogglePlay: () -> Unit,
    onForward: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scale by animateFloatAsState(if (isPlaying) 1f else 1.05f, label = "playScale")
    val config = LocalConfiguration.current
    val compact = config.screenHeightDp < 400 || config.screenWidthDp < 360
    val side = Modifier.size(if (compact) 48.dp else 56.dp)
        .background(Color(0xA81B1C29), CircleShape)
        .border(1.dp, HeColors.HairlineHi, CircleShape)

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 18.dp else 30.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onRewind, modifier = side) {
            Icon(Icons.Rounded.Replay10, "快退 10 秒", Modifier.size(28.dp), tint = Color.White)
        }
        Box(contentAlignment = Alignment.Center) {
            IconButton(
                onClick = onTogglePlay,
                modifier = Modifier.size(if (compact) 62.dp else 78.dp).scale(scale)
                    .shadow(8.dp, CircleShape).background(HeColors.CtaGradient, CircleShape)
                    .border(1.dp, Color(0x60FFFFFF), CircleShape),
            ) {
                Icon(
                    when {
                        status is PlayerStatus.Ended -> Icons.Rounded.Replay
                        isPlaying -> Icons.Rounded.Pause
                        else -> Icons.Rounded.PlayArrow
                    },
                    when {
                        status is PlayerStatus.Ended -> "重新播放"
                        isPlaying -> "暂停"
                        else -> "播放"
                    },
                    Modifier.size(if (compact) 36.dp else 45.dp),
                    tint = Color(0xFF251E43),
                )
            }
            if (loading) CircularProgressIndicator(
                Modifier.matchParentSize().padding(4.dp),
                color = Color(0xC74A3877), strokeWidth = 2.dp,
            )
        }
        IconButton(onClick = onForward, modifier = side) {
            Icon(Icons.Rounded.Forward10, "快进 10 秒", Modifier.size(28.dp), tint = Color.White)
        }
    }
}
