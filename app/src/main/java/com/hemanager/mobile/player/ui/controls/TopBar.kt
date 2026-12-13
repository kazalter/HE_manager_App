package com.hemanager.mobile.player.ui.controls

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hemanager.mobile.ui.theme.HeColors

@Composable
fun TopControlBar(
    title: String,
    favorite: Boolean,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onLockClick: () -> Unit,
    onRotate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val config = LocalConfiguration.current
    val phone = config.smallestScreenWidthDp < 600
    val landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
    val capsule = Modifier.background(Color(0x95191A25), CircleShape)
        .border(1.dp, HeColors.HairlineMid, CircleShape)
    Row(
        modifier.fillMaxWidth().padding(horizontal = if (phone) 12.dp else 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = capsule.size(48.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White)
        }
        Text(
            text = title.ifBlank { "视频" },
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            fontSize = if (phone) 16.sp else 19.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
        )
        Row(capsule, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    if (favorite) "取消收藏" else "收藏",
                    tint = if (favorite) HeColors.VideoAccent else Color.White,
                )
            }
            IconButton(onClick = onLockClick) {
                Icon(Icons.Outlined.Lock, "锁定", tint = Color.White, modifier = Modifier.size(21.dp))
            }
            if (phone) {
                IconButton(onClick = onRotate) {
                    Icon(Icons.Outlined.ScreenRotation, if (landscape) "切换竖屏" else "切换横屏", tint = Color.White)
                }
            }
        }
    }
}
