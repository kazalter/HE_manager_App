package com.hemanager.mobile.feature.tools

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.hemanager.mobile.ui.host.SidebarHeading
import com.hemanager.mobile.ui.host.SidebarRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.hemanager.mobile.ui.theme.ArchiveMark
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
        val split = maxWidth >= 820.dp && destination.isNotEmpty() &&
            !com.hemanager.mobile.ui.host.LocalStageFullscreen.current.value
        val sidebarWidth = if (maxWidth >= 1060.dp) 282.dp else 254.dp
        Row(Modifier.fillMaxSize()) {
            if (split) {
                ToolSidebar(discover, admin, destination, account?.optString("username"),
                    width = sidebarWidth,
                    back = back, open = { chosenTitle = ""; chosenSource = 0; onOpen(it) })
            } else if (destination.isEmpty()) Box(Modifier.weight(1f)) {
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
                            "settings" -> preferences(back)
                            "creators" -> CreatorsScreen(serverUrl, token, back, onLogout)
                            "recommended-collection" -> RecommendedCollectionScreen(serverUrl, token, back, onLogout)
                            "wnacg", "asmr" -> NativeSourceScreen(serverUrl, token, destination, back, onLogout, chosenTitle, chosenSource)
                            "x" -> NativeXScreen(serverUrl, token, back, onLogout)
                            "stats" -> StatsScreen(serverUrl, token, back, onLogout)
                            "tags" -> TagsScreen(serverUrl, token, back, onLogout)
                            "media" -> NativeMediaScreen(serverUrl, token, back, onLogout)
                            "external" -> NativeExternalScreen(serverUrl, token, back, onLogout)
                            "pawchive" -> NativePawchiveScreen(serverUrl, token, back, onLogout)
                            "recommend" -> NativeRecommendScreen(serverUrl, token, admin, back, onLogout)
                            "live2d" -> LiveGallery(serverUrl, token, back)
                            "bd2" -> SpineWebGallery(Catalog.Spine, serverUrl, token, back)
                            "crosscore" -> SpineWebGallery(Catalog.CrossCore, serverUrl, token, back)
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
private val groups = listOf(
    "我的媒体库" to listOf(Entry("creators","创作者",Icons.Outlined.People),
        Entry("recommended-collection", RecommendedCollectionTitle, Icons.Outlined.FavoriteBorder),
        Entry("stats","统计看板",Icons.Outlined.Insights),
        Entry("tags","标签管理",Icons.AutoMirrored.Filled.Label), Entry("media","媒体管理",Icons.Outlined.VideoLibrary)),
    "Live2D 图鉴" to galleries.map { Entry(it.route, it.title, it.icon) },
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
                    item(span = { GridItemSpan(maxLineSpan) }) { CatalogGroup(externalSources, open) }
                }
                item(span = { GridItemSpan(maxLineSpan) }) { SectionHeading("Live2D 图鉴") }
                item(span = { GridItemSpan(maxLineSpan) }) { CatalogGroup(galleries, open) }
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
    Text(title, Modifier.padding(start = 4.dp, top = 8.dp), style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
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
    var grid by rememberSaveable { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }
    val api = remember(server, token) { NativeApi(server, token) }
    var rows by remember(type) { mutableStateOf<List<JSONObject>?>(null) }
    var error by remember(type) { mutableStateOf("") }
    var page by rememberSaveable(type) { mutableIntStateOf(0) }
    var total by remember(type) { mutableIntStateOf(0) }
    LaunchedEffect(api, type, retry, page) {
        rows = null
        error = ""
        try {
            val response = api.request(query("/external/favorites", "source_type" to type, "limit" to 6, "offset" to page * 6))
            rows = (response.value as org.json.JSONArray).objects()
            total = response.total ?: rows.orEmpty().size
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is NativeApiException && e.status == 401 && e.sessionExpired) onLogout()
            else error = e.message ?: "无法读取同步记录"
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CollectionHeading("已同步收藏") { LayoutToggle(grid) { grid = !grid } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("wnacg" to "漫画", "asmr" to "音声").forEach { (value, title) ->
                FilterChip(selected = value == type, onClick = { type = value }, label = { Text(title) })
            }
        }
        com.hemanager.mobile.ui.host.PagedViewport(Modifier.fillMaxWidth(), pagination = {
            NativePagination(page, total, 6, rows != null || error.isNotBlank()) { page = it }
        }) {
            when {
                error.isNotEmpty() -> TextButton(onClick = { retry++ }) { Text("加载失败 · 重试") }
                rows == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                rows.isNullOrEmpty() -> Text("暂无同步记录", color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> {
                    val records = rows.orEmpty()
                    if (grid) {
                        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(records.size) { i ->
                                val row = records[i]
                                Column(Modifier.width(136.dp).clip(RoundedCornerShape(14.dp))
                                    .clickable { open(type, row) }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.fillMaxWidth().aspectRatio(if (type == "wnacg") .76f else 1f)
                                        .clip(RoundedCornerShape(14.dp)).background(ToolPalette.inset),
                                        contentAlignment = Alignment.Center) {
                                        Icon(if (type == "wnacg") Catalog.Manga.icon else Catalog.Audio.icon, null)
                                        CollectionImage(api, "/external/favorites/${row.optInt("id")}/cover", Modifier.fillMaxSize())
                                    }
                                    Text(row.text("title"), maxLines = 2, style = MaterialTheme.typography.bodyMedium,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                }
                            }
                        }
                    } else Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
                        Column {
                            records.forEachIndexed { index, row ->
                                Row(Modifier.fillMaxWidth().clickable { open(type, row) }.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Surface(Modifier.size(44.dp), shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(if (type == "wnacg") Icons.AutoMirrored.Outlined.MenuBook else Icons.Outlined.Headphones, null)
                                            CollectionImage(api, "/external/favorites/${row.optInt("id")}/cover", Modifier.fillMaxSize())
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
}

@Composable
private fun ToolSidebar(
    discover: Boolean,
    admin: Boolean,
    current: String,
    username: String?,
    width: androidx.compose.ui.unit.Dp,
    back: () -> Unit,
    open: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.width(width).fillMaxHeight().background(colors.surface)
        .safeDrawingPadding().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (discover) "发现" else "更多", Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (!discover && !username.isNullOrBlank()) {
                    Text(username, color = colors.onSurfaceVariant, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = back) {
                Icon(Icons.Outlined.GridView, "返回目录", tint = colors.primary)
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 10.dp), color = colors.outlineVariant)
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
            .selectableGroup().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (discover) {
                if (admin) {
                    SidebarHeading("收藏来源")
                    externalSources.forEach { source ->
                        SidebarRow(source.title, source.icon, current == source.route,
                            { open(source.route) }, iconBrush = source.gradient, revealSelected = true)
                    }
                }
                SidebarHeading("Live2D 图鉴")
                galleries.forEach { source ->
                    SidebarRow(source.title, source.icon, current == source.route,
                        { open(source.route) }, iconBrush = source.gradient, revealSelected = true)
                }
                SidebarHeading("推荐")
                SidebarRow("漫画推荐", Icons.Outlined.AutoAwesome, current == "recommend",
                    { open("recommend") }, revealSelected = true)
            } else {
                groups.forEach { (title, entries) ->
                    val visible = entries.filter { it.key !in restricted || admin }
                    if (visible.isNotEmpty()) {
                        SidebarHeading(title, compact = true)
                        visible.forEach { entry ->
                            SidebarRow(entry.name, entry.icon, current == entry.key, { open(entry.key) },
                                iconBrush = galleries.firstOrNull { it.route == entry.key }?.gradient,
                                revealSelected = true, compact = true)
                        }
                    }
                }
            }
        }
    }
}
