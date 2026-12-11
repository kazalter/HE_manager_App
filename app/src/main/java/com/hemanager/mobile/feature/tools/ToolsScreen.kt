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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.hemanager.mobile.ui.theme.ArchiveMark
import com.hemanager.mobile.ui.theme.DarkToolTheme
import com.hemanager.mobile.feature.creators.CreatorsScreen
import org.json.JSONObject

@Composable
internal fun ToolsScreen(
    serverUrl: String,
    token: String,
    discover: Boolean,
    destination: String,
    onOpen: (String) -> Unit,
    account: JSONObject?,
    accountError: String,
    retry: () -> Unit,
    onLogout: () -> Unit,
    preferences: @Composable (() -> Unit) -> Unit,
) {
    var chosenTitle by rememberSaveable { mutableStateOf("") }
    var chosenSource by rememberSaveable { mutableIntStateOf(0) }
    // Keep each tool's saved state outside the permission-dependent subtree. A
    // recreated activity must fetch account permissions again before mounting it.
    val destinationStates = rememberSaveableStateHolder()
    val destinationStateKey = "${destination.length}:$destination${chosenTitle.length}:$chosenTitle:$chosenSource"
    val back = { onOpen("") }
    BackHandler(destination.isNotEmpty(), onBack = back)
    val admin = account?.optBoolean("is_admin") == true
    val scroll = rememberLazyGridState()
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val split = maxWidth >= 820.dp && destination.isNotEmpty()
        Row(Modifier.fillMaxSize()) {
            if (destination.isEmpty() || split) Box(if (split) Modifier.width(306.dp) else Modifier.weight(1f)) {
                Directory(discover, account, serverUrl, token, onLogout, accountError, retry, scroll,
                    open = { chosenTitle = ""; chosenSource = 0; onOpen(it) },
                    openRecord = { type, record ->
                        chosenTitle = record.optString("title")
                        chosenSource = record.optInt("source_id")
                        onOpen(type)
                    })
            }
            if (split) VerticalDivider()
            if (destination.isNotEmpty()) Box(Modifier.weight(1f)) {
                if (destination in restricted && !admin) {
                    Column(Modifier.padding(24.dp)) {
                        Text(if (account == null) accountError.ifBlank { "正在读取账号权限…" } else "需要管理员权限")
                        if (accountError.isNotEmpty()) TextButton(onClick = retry) { Text("重试") }
                        TextButton(onClick = back) { Text("返回") }
                    }
                } else destinationStates.SaveableStateProvider(destinationStateKey) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        when (destination) {
                            "settings" -> DarkToolTheme { preferences(back) }
                            "creators" -> DarkToolTheme { CreatorsScreen(serverUrl, token, back, onLogout) }
                            "wnacg", "asmr" -> NativeSourceScreen(serverUrl, token, destination, back, onLogout, chosenTitle, chosenSource)
                            "x" -> NativeXScreen(serverUrl, token, back, onLogout)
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
    }
}

private data class Entry(val key: String, val name: String, val icon: ImageVector)
private val restricted = setOf("wnacg","asmr","x","external","pawchive","dedup","server","users")
private val sources = listOf(
    Entry("wnacg","WNACG",Icons.Outlined.MenuBook), Entry("x","X 收藏",Icons.Outlined.Bookmarks),
    Entry("asmr","ASMR",Icons.Outlined.Headphones), Entry("pawchive","Pawchive",Icons.Outlined.Collections))
private val groups = listOf(
    "我的媒体库" to listOf(Entry("creators","创作者",Icons.Outlined.People), Entry("stats","统计看板",Icons.Outlined.Insights),
        Entry("tags","标签管理",Icons.AutoMirrored.Filled.Label), Entry("media","媒体管理",Icons.Outlined.VideoLibrary)),
    "图鉴" to listOf(Entry("bd2","BD2 动态",Icons.Outlined.Animation)),
    "管理" to listOf(Entry("external","外部收藏与下载",Icons.Outlined.CloudDownload), Entry("dedup","重复管理",Icons.Outlined.ContentCopy),
        Entry("server","服务器设置",Icons.Outlined.Dns), Entry("users","用户管理",Icons.Outlined.ManageAccounts)),
    "设备与连接" to listOf(Entry("settings","连接设置",Icons.Outlined.Settings))
)

@Composable
private fun Directory(discover: Boolean, account: JSONObject?, server: String, token: String, onLogout: () -> Unit, error: String, retry: () -> Unit,
                      scroll: LazyGridState, open: (String) -> Unit, openRecord: (String, JSONObject) -> Unit) {
    val palette = MaterialTheme.colorScheme
    val admin = account?.optBoolean("is_admin") == true
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        LazyVerticalGrid(columns = GridCells.Adaptive(if (discover) 145.dp else 310.dp), state = scroll,
            modifier = Modifier.widthIn(max = 960.dp).fillMaxSize(),
            contentPadding = PaddingValues(20.dp, 22.dp, 20.dp, 32.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(if (discover) "发现" else "更多", style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
            }
            if (error.isNotBlank()) item(span = { GridItemSpan(maxLineSpan) }) {
                TextButton(onClick = retry) { Text("账号信息加载失败 · 重试") }
            }
            if (discover) {
                if (admin) {
                    item(span = { GridItemSpan(maxLineSpan) }) { SectionHeading("收藏来源") }
                    itemsIndexed(sources, key = { _, e -> e.key }) { i, e ->
                        val accents = listOf(Color(0xFF7255AD), Color(0xFF434354), Color(0xFF2B746E), Color(0xFF995164))
                        val color = accents[i]
                        Surface(onClick = { open(e.key) }, color = color, contentColor = Color.White,
                            shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.heightIn(min = 116.dp).padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                                Icon(e.icon, null, Modifier.size(28.dp))
                                Text(e.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) { SectionHeading("按兴趣探索") }
                item(span = { GridItemSpan(maxLineSpan) }) { EntryGroup(listOf(Entry("recommend","漫画推荐",Icons.Outlined.AutoAwesome)), open) }
                if (admin) item(span = { GridItemSpan(maxLineSpan) }) {
                    SyncedFavorites(server, token, onLogout, openRecord)
                }
            } else {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Surface(color = palette.primaryContainer, shape = RoundedCornerShape(22.dp)) {
                        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            ArchiveMark(Modifier.size(54.dp))
                            Column { Text(account?.optString("username")?.takeIf { it.isNotBlank() } ?: "我的账号",
                                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text(listOfNotNull(if (admin) "管理员" else null, android.net.Uri.parse(server).host)
                                    .joinToString(" · "), style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
                groups.forEach { (title, entries) ->
                    val visible = entries.filter { it.key !in restricted || admin }
                    if (visible.isNotEmpty()) item(key = title) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionHeading(title)
                            EntryGroup(visible, open)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String) {
    Text(title, Modifier.padding(start = 4.dp, top = 8.dp), style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun EntryGroup(entries: List<Entry>, open: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surface, shape = RoundedCornerShape(18.dp)) {
        Column {
            entries.forEachIndexed { i, entry ->
                Row(Modifier.fillMaxWidth().clickable { open(entry.key) }.heightIn(min = 60.dp).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(color = colors.primaryContainer, shape = RoundedCornerShape(10.dp)) {
                        Icon(entry.icon, null, Modifier.padding(8.dp).size(18.dp), tint = colors.primary)
                    }
                    Text(entry.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Icon(Icons.Outlined.ChevronRight, null, tint = colors.onSurfaceVariant)
                }
                if (i < entries.lastIndex) HorizontalDivider(Modifier.padding(start = 60.dp), color = colors.outlineVariant)
            }
        }
    }
}

@Composable
private fun SyncedFavorites(server: String, token: String, onLogout: () -> Unit, open: (String, JSONObject) -> Unit) {
    var type by rememberSaveable { mutableStateOf("wnacg") }
    var retry by remember { mutableIntStateOf(0) }
    val api = remember(server, token) { NativeApi(server, token) }
    var rows by remember(type) { mutableStateOf<List<JSONObject>?>(null) }
    var error by remember(type) { mutableStateOf("") }
    LaunchedEffect(api, type, retry) {
        error = ""
        try {
            rows = api.list(query("/external/favorites", "source_type" to type, "limit" to 6, "offset" to 0))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is NativeApiException && e.status == 401 && e.sessionExpired) onLogout()
            else error = e.message ?: "无法读取同步记录"
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeading("已同步收藏")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("wnacg" to "漫画", "asmr" to "音声").forEach { (value, title) ->
                FilterChip(selected = value == type, onClick = { type = value }, label = { Text(title) })
            }
        }
        when {
            error.isNotEmpty() -> TextButton(onClick = { retry++ }) { Text("加载失败 · 重试") }
            rows == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            rows.isNullOrEmpty() -> Text("暂无同步记录", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> {
                val records = rows.orEmpty()
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
                    Column {
                        records.forEachIndexed { index, row ->
                            Row(Modifier.fillMaxWidth().clickable { open(type, row) }.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Surface(Modifier.size(44.dp), shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(if (type == "wnacg") Icons.Outlined.MenuBook else Icons.Outlined.Headphones, null)
                                        val context = androidx.compose.ui.platform.LocalContext.current
                                        val id = row.optInt("id")
                                        coil.compose.AsyncImage(model = remember(context, server, token, id) {
                                            coil.request.ImageRequest.Builder(context)
                                                .data("$server/external/favorites/$id/cover")
                                                .addHeader("Authorization", "Bearer $token").build()
                                        }, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize())
                                    }
                                }
                                Text(row.optString("title"), Modifier.weight(1f), maxLines = 2,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (index < records.lastIndex) HorizontalDivider(Modifier.padding(start = 68.dp))
                        }
                    }
                }
            }
        }
    }
}
