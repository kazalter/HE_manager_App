package com.hemanager.mobile.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.hemanager.mobile.MediaItem
import com.hemanager.mobile.feature.tools.*

@Composable
internal fun WorkDetail(server: String, token: String, id: Int, neighbors: List<MediaItem>,
    onBack: () -> Unit, onChanged: (MediaItem) -> Unit, onLogout: () -> Unit) {
    val state = rememberNativeActions(server, token, onLogout)
    val context = LocalContext.current
    var item by remember(id) { mutableStateOf(neighbors.find { it.id == id }) }
    var editing by rememberSaveable(id) { mutableStateOf(false) }
    fun reload() = state.run {
        val fresh = MediaItem.fromJson(state.api.get("/media/$id"))
        item = fresh
        onChanged(fresh)
    }
    LaunchedEffect(id, editing) { if (!editing) reload() }
    var hasResumed by remember(id) { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        // The detail stays composed while a player/reader is in front of it. Its id
        // does not change on return, so refresh the saved progress on each later resume.
        if (hasResumed && !editing) {
            reload()
        }
        hasResumed = true
    }
    val closeEditor = { editing = false }
    BackHandler { if (editing) closeEditor() else onBack() }
    if (editing) {
        NativeMediaDetail(server, token, id, closeEditor, onLogout)
        return
    }
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回") }
                Text("作品详情", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { editing = true }) { Text("编辑") }
            }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.error.isNotBlank()) { Text(state.error, color = colors.error); TextButton(onClick = ::reload) { Text("重试") } }
            item?.let { work ->
                Surface(shape = RoundedCornerShape(22.dp), color = colors.surface) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        ShelfCover(work, server, token, Modifier.width((androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp * .28f).dp.coerceIn(80.dp, 160.dp))
                            .aspectRatio(.72f).clip(RoundedCornerShape(13.dp)), large = true)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Text(mediaTypeLabelV2(work.mediaType), color = colors.primary, style = MaterialTheme.typography.labelLarge)
                            Text(work.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text(metaInlineV2(work), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        openItem(context, work, server, token, false, neighbors)
                        if (work.mediaType == "video") onBack()
                    },
                        enabled = !work.missing, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.PlayArrow, null)
                        Text(if (work.missing) "文件缺失" else if (work.viewStatus == "viewing") "继续浏览" else when (work.mediaType) {
                            "manga" -> "开始阅读"; "video" -> "播放视频"; "audio" -> "播放音频"; else -> "查看图片"
                        })
                    }
                    FilledTonalButton(enabled = !state.busy, onClick = { state.run {
                        val fresh = MediaItem.fromJson(state.api.send("/media/$id", obj("favorite" to !work.favorite), "PATCH"))
                        item = fresh
                        onChanged(fresh)
                    } }) {
                        Icon(if (work.favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder, null)
                        Text(if (work.favorite) "已收藏" else "收藏")
                    }
                }
                Text("作品资料", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Surface(shape = RoundedCornerShape(16.dp), color = colors.surface) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val fields = listOf("来源" to (work.sourceSite ?: "本地媒体库"),
                            "评分" to if (work.rating == 0) "尚未评分" else "${work.rating} / 5",
                            "标签" to work.tags.joinToString(" · ") { it.name }.ifEmpty { "暂无标签" })
                        fields.forEach { (label,value) -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(label, color = colors.onSurfaceVariant); Text(value, Modifier.weight(1f))
                        } }
                    }
                }
            }
        }
    }
}
