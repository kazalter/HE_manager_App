package com.hemanager.mobile.feature.tools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.hemanager.mobile.ui.theme.Geist

internal enum class Catalog(
    val route: String, val title: String, val caption: String,
    val icon: ImageVector, val start: Color, val end: Color
) {
    Manga("wnacg", "WNACG", "漫画收藏", Icons.Outlined.MenuBook, Color(0xFF4937A2), Color(0xFF8261CC)),
    Social("x", "X 收藏", "喜欢的帖子", Icons.Outlined.Bookmarks, Color(0xFF191A25), Color(0xFF515768)),
    Audio("asmr", "ASMR", "音声作品", Icons.Outlined.Headphones, Color(0xFF095858), Color(0xFF21877E)),
    Paw("pawchive", "Pawchive", "作者与归档", Icons.Outlined.Pets, Color(0xFF91325A), Color(0xFFC76678)),
    Ships("live2d", "碧蓝航线", "Live2D 皮肤", Icons.Outlined.Sailing, Color(0xFF144A89), Color(0xFF378DB9)),
    Spine("bd2", "BD2 动态", "角色与过场", Icons.Outlined.Animation, Color(0xFF873F20), Color(0xFFCE7843)),
    CrossCore("crosscore", "交错战线", "互动装束与语音", Icons.Outlined.TouchApp, Color(0xFF453475), Color(0xFF8565BD));

    val gradient get() = Brush.linearGradient(listOf(start, end))
}

internal val externalSources = listOf(Catalog.Manga, Catalog.Social, Catalog.Audio, Catalog.Paw)
internal val galleries = listOf(Catalog.Ships, Catalog.Spine, Catalog.CrossCore)

@Composable
internal fun CatalogTile(source: Catalog, open: (String) -> Unit) {
    Surface(onClick = { open(source.route) }, shape = RoundedCornerShape(21.dp), contentColor = Color.White) {
        Box(Modifier.fillMaxWidth().background(source.gradient)) {
            Canvas(Modifier.matchParentSize()) {
                val center = Offset(size.width * .94f, size.height * .22f)
                repeat(6) { i ->
                    drawCircle(Color.White.copy(alpha = .10f), size.height * (.35f + i * .122f),
                        center, style = Stroke(width = 1.dp.toPx()))
                }
                drawCircle(Color.White.copy(alpha = .06f), size.height * .6f, center)
            }
            Column(Modifier.padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(source.icon, null, Modifier.size(31.dp))
                    Spacer(Modifier.weight(1f))
                    Icon(Icons.Outlined.NorthEast, null, Modifier.background(Color.White.copy(.16f), CircleShape)
                        .padding(6.dp).size(15.dp))
                }
                Spacer(Modifier.height(15.dp))
                Text(source.title, fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(source.caption, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(.9f))
            }
        }
    }
}

@Composable
internal fun CatalogGroup(entries: List<Catalog>, open: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val count = when {
            maxWidth < 252.dp -> 1
            maxWidth >= 620.dp -> entries.size
            else -> 2
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            entries.chunked(count).forEach { group ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    group.forEach { entry -> Box(Modifier.weight(1f)) { CatalogTile(entry, open) } }
                }
            }
        }
    }
}

@Composable
internal fun CollectionSearch(
    value: String, placeholder: String, change: (String) -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, submit: (() -> Unit)? = null
) {
    val focus = LocalFocusManager.current
    TextField(value, change, modifier.fillMaxWidth(), singleLine = true, enabled = enabled,
        shape = RoundedCornerShape(17.dp),
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = if (value.isEmpty()) null else ({
            IconButton(onClick = { change("") }, enabled = enabled) { Icon(Icons.Outlined.Cancel, "清空搜索") }
        }),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); submit?.invoke() }),
        colors = TextFieldDefaults.colors(focusedContainerColor = ToolPalette.surface,
            unfocusedContainerColor = ToolPalette.surface, focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent))
}

@Composable
internal fun CollectionTabs(value: String, options: List<Pair<String, String>>, select: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().background(ToolPalette.inset, RoundedCornerShape(16.dp)).padding(4.dp)
        .selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { (id, title) ->
            val active = value == id
            Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                .background(if (active) ToolPalette.surface else Color.Transparent)
                .selectable(active, role = Role.Tab) { if (!active) select(id) }
                .heightIn(min = 48.dp).padding(4.dp), contentAlignment = Alignment.Center) {
                Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                    color = if (active) ToolPalette.accent else ToolPalette.secondaryText)
            }
        }
    }
}

@Composable
internal fun CollectionHeading(title: String, count: Int? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f, fill = false), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            if (count != null) Text(count.toString(), Modifier.padding(start = 8.dp)
            .background(ToolPalette.inset, CircleShape).padding(horizontal = 9.dp, vertical = 3.dp),
            color = ToolPalette.secondaryText, style = MaterialTheme.typography.labelMedium)
        }
        actions()
    }
}

@Composable
internal fun LayoutToggle(grid: Boolean, toggle: () -> Unit) {
    IconButton(onClick = toggle) {
        Icon(if (grid) Icons.Outlined.ViewList else Icons.Outlined.GridView,
            if (grid) "切换为列表" else "切换为网格", tint = ToolPalette.accent)
    }
}

@Composable
internal fun CollectionEmpty(title: String, icon: ImageVector, message: String = "") {
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, Modifier.background(ToolPalette.accentSurface, CircleShape).padding(16.dp).size(32.dp),
            tint = ToolPalette.accent)
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodyMedium, color = ToolPalette.secondaryText)
    }
}

@Composable
internal fun CollectionImage(api: NativeApi, path: String, modifier: Modifier = Modifier) {
    if (path.isBlank()) return
    val context = LocalContext.current
    AsyncImage(remember(context, api, path) {
        ImageRequest.Builder(context).data(api.origin.trimEnd('/') + path)
            .addHeader("Authorization", "Bearer ${api.token}").crossfade(160).build()
    }, null, modifier, contentScale = androidx.compose.ui.layout.ContentScale.Crop)
}

internal fun Dp.columns(minimum: Int) = ((value - 20) / (minimum + 12)).toInt().coerceIn(1, 6)

// Keep one vertical scroll owner for the filters, cards and paging controls.
internal fun <T> LazyListScope.collectionRows(
    entries: List<T>, columns: Int, id: (T) -> String, cell: @Composable (T) -> Unit
) {
    items(entries.chunked(columns), key = { id(it.first()) }) { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { value -> Box(Modifier.weight(1f)) { cell(value) } }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
