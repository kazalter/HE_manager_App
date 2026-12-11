package com.hemanager.mobile.feature.library

// HE OP HeroFeature + QueueRow — 主屏顶部「正在看 + 队列」区块。
// 只在 mediaFilter / statusFilter 全空 且 有 viewing 项时显示，避免和筛选模式冲突。

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hemanager.mobile.MediaItem
import com.hemanager.mobile.ui.op.CodeChip
import com.hemanager.mobile.ui.op.ProgressO
import com.hemanager.mobile.ui.op.TypeChip
import com.hemanager.mobile.ui.theme.GeistMono
import com.hemanager.mobile.ui.theme.HeColors
import com.hemanager.mobile.ui.theme.NotoSansSC
import com.hemanager.mobile.ui.theme.Oxanium

@Composable
internal fun HeroFeature(
    serverUrl: String,
    token: String,
    item: MediaItem,
    onContinue: (Boolean) -> Unit,
    onToggleStar: () -> Unit,
) {
    val accent = typeAccent(item.mediaType)
    val progress = progressFraction(item)
    androidx.compose.material3.Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
        color = HeColors.PanelLight) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            RemoteCoverV2(url = coverUrl(serverUrl, item), authToken = token,
                label = mediaTypeLabelV2(item.mediaType), accent = accent,
                decodeWidthPx = 240, decodeHeightPx = 340, cutDp = 10.dp,
                modifier = Modifier.width(78.dp).aspectRatio(0.7f))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("继续观看", color = HeColors.Yellow, fontSize = 12.sp)
                Text(item.title, color = HeColors.OpWhite, fontWeight = FontWeight.Bold, fontSize = 19.sp,
                    lineHeight = 24.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(progressTextV2(item), color = HeColors.OpWhiteSoft, fontSize = 12.sp)
                if (progress != null) ProgressO(value = progress, height = 3.dp, color = accent)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.FilledTonalButton(onClick = { onContinue(false) }) { Text("继续") }
                    androidx.compose.material3.IconButton(onClick = onToggleStar) {
                        Icon(if (item.favorite) Icons.Default.Star else Icons.Default.StarBorder,
                            if (item.favorite) "取消收藏" else "收藏", tint = HeColors.Yellow)
                    }
                }
            }
        }
    }
}

/**
 * 队列横滑：紧凑 130dp 宽 tile，封面 2:3，TR 黄角，左上索引数字，右下 TypeChip，底部 ProgressO。
 */
@Composable
internal fun QueueRow(
    serverUrl: String,
    token: String,
    items: List<MediaItem>,
    onItemClick: (MediaItem) -> Unit,
) {
    if (items.isEmpty()) return
    Column {
        Text("接着看", style = androidx.compose.material3.MaterialTheme.typography.titleMedium, color = HeColors.OpWhite)
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items.forEachIndexed { index, item ->
                QueueTile(
                    serverUrl = serverUrl,
                    token = token,
                    item = item,
                    index = index + 1,
                    onClick = { onItemClick(item) },
                )
            }
        }
    }
}

/**
 * 浮动列数选择 pill — 图片墙底部居中，黑底毛玻璃感 + // COLS 标签 + 5 个数字按钮。
 */
@Composable
internal fun ColsPill(
    currentColumns: Int,
    onColumnsChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = listOf(3, 4, 5, 6, 7)
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.78f))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            "//",
            color = HeColors.Yellow,
            fontFamily = GeistMono,
            fontWeight = FontWeight.Bold,
            fontSize = 12.5.sp,
        )
        Text(
            "COLS",
            color = HeColors.OpWhiteSoft,
            fontFamily = Oxanium,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            letterSpacing = 1.2.sp,
        )
        Spacer(Modifier.width(4.dp))
        options.forEach { col ->
            val active = col == currentColumns
            val cellShape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp)
            Box(
                modifier = Modifier
                    .size(width = 24.dp, height = 24.dp)
                    .clip(cellShape)
                    .background(if (active) HeColors.Yellow else Color.Transparent)
                    .clickable { onColumnsChange(col) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    col.toString(),
                    color = if (active) HeColors.OnYellow else HeColors.OpWhiteSoft,
                    fontFamily = GeistMono,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun QueueTile(
    serverUrl: String,
    token: String,
    item: MediaItem,
    index: Int,
    onClick: () -> Unit,
) {
    val progress = progressFraction(item)
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .width(130.dp)
            .clip(shape)
            .background(HeColors.Panel)
            .clickable(onClick = onClick),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f),
            ) {
                RemoteCoverV2(
                    url = coverUrl(serverUrl, item),
                    authToken = token,
                    label = mediaTypeLabelV2(item.mediaType),
                    accent = typeAccent(item.mediaType),
                    decodeWidthPx = 260,
                    decodeHeightPx = 390,
                    cutDp = 0.dp,
                    modifier = Modifier.fillMaxSize(),
                )
                // 索引数字 01/02/...
                CodeChip(
                    text = index.toString().padStart(2, '0'),
                    color = HeColors.OpWhite,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                )
                TypeChip(
                    mediaType = item.mediaType,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp),
                )
                if (progress != null) {
                    ProgressO(
                        value = progress,
                        height = 2.dp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                item.title,
                color = HeColors.OpWhite,
                fontFamily = NotoSansSC,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}
