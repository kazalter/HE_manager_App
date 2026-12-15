package com.hemanager.mobile.feature.library

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.ContentScale
import com.hemanager.mobile.MediaItem

@Composable
internal fun ShelfHeader(
    favorites: Boolean, search: String, onSearch: (String) -> Unit, selected: String,
    kinds: List<FilterOption>, onKind: (String) -> Unit, mode: LibraryViewMode,
    onMode: (LibraryViewMode) -> Unit, filterActive: Boolean, onFilter: () -> Unit,
    onRefresh: () -> Unit, onMenu: () -> Unit, onReshuffle: (() -> Unit)?,
    columns: Int, columnOptions: IntRange, galleryMode: Boolean,
    onColumnsSelected: (Int) -> Unit, columnsEnabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val short = LocalConfiguration.current.screenHeightDp < 500
    Surface(color = colors.surface, shape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)) {
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 18.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { focus.clearFocus(); onMenu() }) { Icon(Icons.Outlined.Menu, "媒体库菜单", Modifier.size(28.dp)) }
                Text(if (favorites) "收藏" else "媒体库", Modifier.weight(1f),
                    style = if (short) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold)
                if (onReshuffle != null) {
                    TextButton(onClick = { focus.clearFocus(); onReshuffle() }) {
                        Icon(Icons.Outlined.Shuffle, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("换一批")
                    }
                } else IconButton(onClick = onRefresh) { Icon(Icons.Outlined.Refresh, "刷新") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(colors.surfaceVariant)
                    .padding(start = 13.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Search, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                    BasicTextField(search, onSearch, Modifier.weight(1f).padding(horizontal = 8.dp)
                        .semantics { contentDescription = "搜索作品标题" }, singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                        cursorBrush = SolidColor(colors.primary), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                        decorationBox = { field -> Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                            if (search.isEmpty()) Text("搜索作品标题", color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            field()
                        } })
                    if (search.isNotEmpty()) IconButton(onClick = { onSearch("") }) { Icon(Icons.Outlined.Close, "清除搜索") }
                }
                LibraryColumnsButton(columns, columnOptions, detailMode = !galleryMode && mode == LibraryViewMode.Detail,
                    onColumnsSelected = { focus.clearFocus(); onColumnsSelected(it) },
                    onDetailSelected = if (galleryMode) null else { { focus.clearFocus(); onMode(LibraryViewMode.Detail) } },
                    enabled = columnsEnabled)
                IconButton(onClick = { focus.clearFocus(); onFilter() }, modifier = Modifier.semantics {
                    stateDescription = if (filterActive) "已启用筛选" else "未启用筛选"
                }) { Icon(Icons.Outlined.Tune, "筛选与排序",
                    tint = if (filterActive) colors.primary else colors.onSurfaceVariant) }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                kinds.forEach { option ->
                    val active = selected == option.value
                    Surface(onClick = { onKind(option.value) }, modifier = Modifier.semantics { this.selected = active }, shape = CircleShape,
                        color = if (active) colors.primaryContainer else Color.Transparent,
                        contentColor = if (active) colors.primary else colors.onSurfaceVariant) {
                        Text(option.label, Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

private fun typeIcon(type: String) = when (type) {
    "video" -> Icons.Outlined.Movie
    "audio" -> Icons.Outlined.Headphones
    "image" -> Icons.Outlined.PhotoLibrary
    else -> Icons.Outlined.AutoStories
}

@Composable
internal fun ShelfCover(item: MediaItem, server: String, token: String, modifier: Modifier, large: Boolean = false, width: Int = 0, height: Int = 0) {
    val stops = when (item.mediaType) {
        "video" -> listOf(Color(0xFF576686), Color(0xFF28324E))
        "audio" -> listOf(Color(0xFF9F736F), Color(0xFF513E57))
        "image" -> listOf(Color(0xFF548583), Color(0xFF2F4B60))
        else -> listOf(Color(0xFF83769E), Color(0xFF4B4165))
    }
    if (width > 0 && height > 0) {
        // The shelf already knows its cell size. Avoid a subcomposition for every cover.
        val url = remember(server, item.coverPath) { coverUrl(server, item) }
        Box(modifier.background(stops.last()), contentAlignment = Alignment.Center) {
            Icon(typeIcon(item.mediaType), null, Modifier.size(32.dp), tint = Color.White.copy(alpha = .7f))
            CoilCoverImage(url, token, item.title, width, height, crossfadeMillis = 0,
                modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        }
        return
    }
    val density = LocalDensity.current
    BoxWithConstraints(modifier.background(Brush.linearGradient(stops)), contentAlignment = Alignment.Center) {
        val widthPx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
        val heightPx = with(density) { maxHeight.roundToPx() }.coerceAtLeast(1)
        Icon(typeIcon(item.mediaType), null, Modifier.size(if (large) 52.dp else 32.dp), tint = Color.White.copy(alpha = .7f))
        CoilCoverImage(coverUrl(server, item), token, item.title, widthPx, heightPx,
            modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
internal fun ShelfSpotlight(item: MediaItem, server: String, token: String, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(listOf(Color(0xFF29243E),
        Color(0xFF504366), Color(0xFF706489)))).clickable(onClick = onOpen).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(if (item.viewStatus == "viewing") "继续浏览" else "最近入库", color = Color(0xFFE5D9FF),
                style = MaterialTheme.typography.labelLarge)
            Text(item.title, color = Color.White, style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(mediaTypeLabelV2(item.mediaType), color = Color.White.copy(alpha = .88f))
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(16.dp), tint = Color.White)
            }
        }
        ShelfCover(item, server, token, Modifier.width(96.dp).aspectRatio(.75f).clip(RoundedCornerShape(12.dp)))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ShelfTile(item: MediaItem, server: String, token: String, mode: LibraryViewMode,
    controller: SwipeRevealController, coverWidthPx: Int, coverHeightPx: Int, onOpen: () -> Unit, onDetail: () -> Unit, onAction: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val colors = MaterialTheme.colorScheme
    SwipeRevealCard(itemKey = item.id, controller = controller, shape = shape,
        actions = { slide -> QuickActionsPaneV2(item, onAction, slide) }) {
        Box(Modifier.fillMaxWidth().background(colors.background)
            .combinedClickable(onClick = { if (controller.openKey != null) controller.close() else onOpen() },
                onLongClickLabel = "作品操作", onLongClick = { controller.close(); menu = true })) {
            val cover: @Composable (Modifier) -> Unit = { modifier ->
                Box(modifier.clip(shape)) {
                    ShelfCover(item, server, token, Modifier.matchParentSize(), width = coverWidthPx, height = coverHeightPx)
                    if (item.favorite) Icon(Icons.Outlined.Favorite, "已收藏", Modifier.align(Alignment.TopEnd)
                        .padding(7.dp).background(Color.Black.copy(alpha = .55f), CircleShape).padding(4.dp).size(16.dp),
                        tint = Color(0xFFFFB2C4))
                    progressFraction(item)?.let { progress ->
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp))
                    }
                }
            }
            val caption: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(metaInlineV2(item), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (item.mediaType == "video" || item.mediaType == "image") {
                        IconButton(onClick = onDetail, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Outlined.Info, "作品详情：${item.title}", Modifier.size(21.dp), tint = colors.onSurfaceVariant)
                        }
                    }
                }
            }
            if (mode == LibraryViewMode.Detail) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    cover(Modifier.width(68.dp).aspectRatio(3f / 4f)
                        .semantics(mergeDescendants = true) {}
                        .clearAndSetSemantics { contentDescription = "封面：${item.title}" })
                    Column(Modifier.weight(1f)) { caption() }
                }
            } else Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                // Weighted columns can differ by one pixel. Round the shared 3:4 height only once.
                cover(Modifier.fillMaxWidth().height(with(LocalDensity.current) { coverHeightPx.toDp() })
                    .semantics(mergeDescendants = true) {}
                    .clearAndSetSemantics { contentDescription = "封面：${item.title}" })
                caption()
            }
            if (menu) DropdownMenu(true, { menu = false }) {
                DropdownMenuItem(text = { Text("作品详情") }, leadingIcon = { Icon(Icons.Outlined.Info, null) },
                    onClick = { menu = false; onDetail() })
                listOf("favorite" to if (item.favorite) "取消收藏" else "收藏", "tag" to "管理标签", "remove" to "移除作品").forEach { (action,label) ->
                    DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; onAction(action) })
                }
            }
        }
    }
}

@Composable
internal fun ShelfEmpty(favorites: Boolean, filtered: Boolean, onResetFilters: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(if (favorites) Icons.Outlined.FavoriteBorder else Icons.Outlined.CollectionsBookmark, null,
            Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
        Text(if (filtered) "没有找到作品" else if (favorites) "还没有收藏" else "媒体库暂无作品",
            style = MaterialTheme.typography.titleMedium)
        if (filtered) TextButton(onClick = onResetFilters) { Text("清除筛选") }
        else if (favorites) Text("在作品详情点按爱心，即可在这里找到它。", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
