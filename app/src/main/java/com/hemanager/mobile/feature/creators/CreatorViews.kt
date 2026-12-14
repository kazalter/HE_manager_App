package com.hemanager.mobile.feature.creators

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.hemanager.mobile.Creator
import com.hemanager.mobile.CreatorDetail
import com.hemanager.mobile.MediaItem
import com.hemanager.mobile.data.image.coverImageRequest
import com.hemanager.mobile.feature.library.ShelfCover
import com.hemanager.mobile.feature.library.creatorThumbUrl
import com.hemanager.mobile.feature.library.formatDuration
import com.hemanager.mobile.feature.library.mediaTypeLabelV2

@Composable
internal fun CreatorsListView(
    serverUrl: String,
    token: String,
    pages: com.hemanager.mobile.ui.host.LocalPages<Creator>,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    typeFilter: String,
    typeFilters: List<Pair<String, String>>,
    onTypeFilterChange: (String) -> Unit,
    listState: LazyGridState,
    onBack: () -> Unit,
    onCreatorClick: (Creator) -> Unit,
) {
    val creators = pages.items
    CreatorPage(onBack) { compact ->
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup()
                .padding(horizontal = 16.dp, vertical = if (compact) 0.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for ((value, label) in typeFilters) {
                FilterChip(typeFilter == value, { onTypeFilterChange(value) }, { Text(label) })
            }
            if (!loading && error == null) {
                Text("${pages.total} 位", Modifier.padding(start = 4.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        com.hemanager.mobile.ui.host.PagedViewport(Modifier.weight(1f).fillMaxWidth(), pagination = {
            if (!loading && error == null) pages.Controls { listState.requestScrollToItem(0) }
        }) {
            when {
                loading || error != null || creators.isEmpty() -> Box(
                    Modifier.fillMaxSize(), contentAlignment = Alignment.Center,
                ) {
                    CreatorStatus(loading, error, "暂无创作者", onRetry)
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(if (compact) 174.dp else 144.dp),
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = if (pages.total > 24) 56.dp else 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(creators, key = { it.key }) { creator ->
                        CreatorCard(creator, serverUrl, token, compact) { onCreatorClick(creator) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CreatorDetailView(
    serverUrl: String,
    token: String,
    creator: Creator,
    detail: CreatorDetail?,
    detailLoading: Boolean,
    detailError: String?,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onMediaClick: (MediaItem) -> Unit,
) {
    val works = detail?.media.orEmpty()
    val pages = com.hemanager.mobile.ui.host.rememberPages(works, creator.key)
    val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val profile = detail?.creator?.takeIf { it.key == creator.key } ?: creator
    CreatorPage(onBack) { compact ->
        com.hemanager.mobile.ui.host.PagedViewport(Modifier.weight(1f).fillMaxWidth(), pagination = {
            pages.Controls { grid.requestScrollToItem(0) }
        }) {
            LazyVerticalGrid(
                state = grid,
                columns = GridCells.Adaptive(if (compact) 160.dp else 111.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = if (pages.total > 24) 56.dp else 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 14.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    CreatorProfile(profile, works, serverUrl, token, compact, onMediaClick)
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("作品集", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                }
                if (detailLoading || detail == null || works.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        CreatorStatus(detailLoading,
                            detailError ?: if (!detailLoading && detail == null) "加载创作者作品失败" else null,
                            "暂无作品", onRetry)
                    }
                } else {
                    items(pages.items, key = { it.id }) { work ->
                        WorkCard(work, serverUrl, token, compact) { onMediaClick(work) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CreatorPage(onBack: () -> Unit, content: @Composable ColumnScope.(Boolean) -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        val compact = maxHeight < 520.dp || LocalDensity.current.fontScale > 1.3f
        Column(Modifier.widthIn(max = 1080.dp).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = if (compact) 48.dp else 60.dp)
                    .padding(start = 4.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
                Text("创作者", Modifier.semantics { heading() },
                    style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold)
            }
            content(compact)
        }
    }
}

@Composable
private fun CreatorCard(creator: Creator, server: String, token: String, compact: Boolean, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        if (compact) {
            Row(
                Modifier.padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CreatorPortrait(creator, server, token, Modifier.size(54.dp).clip(RoundedCornerShape(12.dp)))
                CreatorCardLabel(creator, Modifier.weight(1f))
            }
        } else {
            CreatorPortrait(creator, server, token, Modifier.fillMaxWidth().aspectRatio(1.6f))
            CreatorCardLabel(creator, Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
        }
    }
}

@Composable
private fun CreatorCardLabel(creator: Creator, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(creator.label(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("${creator.sourceLabel()} · ${creator.mediaCount} 部", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CreatorProfile(
    creator: Creator, works: List<MediaItem>, server: String, token: String, compact: Boolean,
    onMediaClick: (MediaItem) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(Brush.horizontalGradient(listOf(colors.primaryContainer, colors.surfaceContainerHigh)))
            .padding(if (compact) 10.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CreatorPortrait(creator, server, token,
                Modifier.size(if (compact) 48.dp else 68.dp).clip(RoundedCornerShape(14.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(creator.label(),
                    style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                    color = colors.onSurface, fontWeight = FontWeight.Bold,
                    maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                val handle = creator.screenName.takeIf { creator.kind == "x" && it.isNotBlank() }
                    ?.let { "@$it" }?.takeUnless { it == creator.label() }
                Text(listOfNotNull(creator.sourceLabel(), handle, "${creator.mediaCount} 部作品").joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurface,
                    maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!compact && works.isNotEmpty()) {
            Text("已收藏 ${works.count { it.favorite }} 部 · 已看完 ${works.count { it.viewStatus == "viewed" }} 部",
                color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
            FilledTonalButton(onClick = { onMediaClick(works.first()) }) {
                Text("打开首部作品")
                Spacer(Modifier.width(6.dp))
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(16.dp))
            }
        }
    }
}

private fun Creator.sourceLabel() = if (kind == "x") "X 作者" else "漫画作者"

@Composable
private fun CreatorPortrait(creator: Creator, server: String, token: String, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val url = creatorThumbUrl(server, creator.coverPath)
    BoxWithConstraints(
        modifier.background(Brush.linearGradient(listOf(colors.primaryContainer, colors.secondaryContainer))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Outlined.Person, null, Modifier.size(28.dp), tint = colors.onPrimaryContainer)
        if (url != null) {
            val density = LocalDensity.current
            val width = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
            val height = with(density) { maxHeight.roundToPx() }.coerceAtLeast(1)
            val request = remember(context, url, token, width, height) {
                coverImageRequest(context = context, url = url, reqWidth = width, reqHeight = height, authToken = token)
            }
            AsyncImage(request, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
private fun WorkCard(item: MediaItem, server: String, token: String, compact: Boolean, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        if (compact) {
            Row(Modifier.padding(7.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkCover(item, server, token, Modifier.size(width = 42.dp, height = 50.dp).clip(RoundedCornerShape(8.dp)))
                WorkLabel(item, Modifier.weight(1f))
            }
        } else {
            WorkCover(item, server, token, Modifier.fillMaxWidth().aspectRatio(.8f))
            WorkLabel(item, Modifier.padding(9.dp))
        }
    }
}

@Composable
private fun WorkCover(item: MediaItem, server: String, token: String, modifier: Modifier) {
    Box(modifier) {
        ShelfCover(item, server, token, Modifier.matchParentSize())
        if (item.favorite) {
            Surface(Modifier.align(Alignment.TopEnd).padding(4.dp), shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(Icons.Outlined.Favorite, "已收藏", Modifier.padding(3.dp).size(14.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}

@Composable
private fun WorkLabel(item: MediaItem, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            if (item.mediaType == "video" && item.duration > 0) formatDuration(item.duration)
            else mediaTypeLabelV2(item.mediaType),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CreatorStatus(loading: Boolean, error: String?, empty: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
        } else if (error != null) {
            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onRetry) { Text("重试") }
        } else {
            Text(empty, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
