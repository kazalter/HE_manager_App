package com.hemanager.mobile.feature.tools

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hemanager.mobile.ui.theme.HeColors
import org.json.JSONObject

@Composable
internal fun ToolsScreen(
    serverUrl: String,
    token: String,
    onBack: () -> Unit,
    onLogout: () -> Unit,
    onDetailChanged: (Boolean) -> Unit
) {
    val state = rememberNativeActions(serverUrl, token, onLogout)
    var destination by rememberSaveable(serverUrl, token) { mutableStateOf("") }
    var account by remember { mutableStateOf<JSONObject?>(null) }
    val back = { destination = "" }

    suspend fun loadAccount() {
        account = state.api.get("/auth/me")
    }

    LaunchedEffect(Unit) {
        state.run { loadAccount() }
    }

    LaunchedEffect(destination) {
        onDetailChanged(destination.isNotBlank())
    }

    DisposableEffect(Unit) {
        onDispose { onDetailChanged(false) }
    }

    BackHandler {
        if (destination.isNotBlank()) destination = "" else onBack()
    }

    val admin = account?.optBoolean("is_admin") == true

    val directoryState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Measured after the app rail, so floating windows follow the same layout as full screen.
        val split = maxWidth >= 900.dp && destination.isNotEmpty()
        Row(Modifier.fillMaxSize()) {
            if (destination.isEmpty() || split) {
                Box(if (split) Modifier.width(284.dp) else Modifier.weight(1f)) {
                    ToolDirectory(admin, destination, state.busy, state.error, directoryState,
                        onRetry = { state.run { loadAccount() } }, onOpen = { destination = it })
                }
            }
            if (split) VerticalDivider(color = HeColors.Hairline)
            if (destination.isNotEmpty()) Box(Modifier.weight(1f)) {
                when (destination) {
                    "stats" -> StatsScreen(serverUrl, token, back, onLogout)
                    "tags" -> TagsScreen(serverUrl, token, back, onLogout)
                    "media" -> NativeMediaScreen(serverUrl, token, back, onLogout)
                    "external" -> NativeExternalScreen(serverUrl, token, back, onLogout)
                    "pawchive" -> NativePawchiveScreen(serverUrl, token, back, onLogout)
                    "recommend" -> NativeRecommendScreen(serverUrl, token, admin, back, onLogout)
                    "bd2" -> NativeBd2Screen(serverUrl, token, admin, back, onLogout)
                    "dedup" -> NativeDedupScreen(serverUrl, token, back, onLogout)
                    "server" -> NativeServerScreen(serverUrl, token, back, onLogout)
                    "users" -> NativeUsersScreen(serverUrl, token, back, onLogout)
                }
            }
        }
    }
}

private data class ToolEntry(
    val route: String,
    val title: String,
    val summary: String,
    val icon: ImageVector,
)

private val sections = listOf(
    "我的媒体库" to listOf(
        ToolEntry("media", "媒体管理", "编辑资料、进度和评分", Icons.Outlined.VideoLibrary),
        ToolEntry("tags", "标签管理", "整理标签与命名空间", Icons.AutoMirrored.Filled.Label),
        ToolEntry("stats", "统计看板", "查看容量、增长和观看记录", Icons.Outlined.Insights),
    ),
    "发现" to listOf(
        ToolEntry("recommend", "漫画推荐", "按阅读偏好找作品", Icons.Outlined.AutoAwesome),
        ToolEntry("bd2", "BD2 动态", "浏览角色、皮肤和动画", Icons.Outlined.Animation),
    ),
    "导入与维护" to listOf(
        ToolEntry("external", "外部收藏与下载", "来源同步、归档与下载任务", Icons.Outlined.CloudDownload),
        ToolEntry("pawchive", "Pawchive", "浏览作者、帖子和附件", Icons.Outlined.Collections),
        ToolEntry("dedup", "重复管理", "对比候选并处理重复文件", Icons.Outlined.ContentCopy),
        ToolEntry("server", "服务器设置", "目录、扫描与代理", Icons.Outlined.Dns),
        ToolEntry("users", "用户管理", "管理账号与访问权限", Icons.Outlined.ManageAccounts),
    ),
)

@Composable
private fun ToolDirectory(
    admin: Boolean,
    destination: String,
    busy: Boolean,
    error: String,
    scroll: LazyGridState,
    onRetry: () -> Unit,
    onOpen: (String) -> Unit,
) {
    ToolPage(title = "发现与工具", onBack = null, actions = {
        IconButton(onClick = onRetry, enabled = !busy) { Icon(Icons.Outlined.Refresh, "刷新") }
    }) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(248.dp), state = scroll,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (busy) item(span = { GridItemSpan(maxLineSpan) }) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (error.isNotBlank()) item(span = { GridItemSpan(maxLineSpan) }) { ToolError(error, onRetry) }
            sections.forEach { (title, entries) ->
                if (title != "导入与维护" || admin) {
                    item(key = title, span = { GridItemSpan(maxLineSpan) }) {
                        Text(title, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp),
                            color = HeColors.OpWhiteSoft, style = MaterialTheme.typography.titleSmall)
                    }
                    items(entries, key = { it.route }) { entry ->
                        val selected = entry.route == destination
                        Surface(onClick = { onOpen(entry.route) }, shape = RoundedCornerShape(16.dp),
                            color = if (selected) HeColors.YellowSoft else HeColors.PanelLight) {
                            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Icon(entry.icon, null, tint = HeColors.Yellow, modifier = Modifier.size(24.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(entry.title, color = HeColors.OpWhite, style = MaterialTheme.typography.titleMedium)
                                    Text(entry.summary, color = HeColors.OpWhiteSoft, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
