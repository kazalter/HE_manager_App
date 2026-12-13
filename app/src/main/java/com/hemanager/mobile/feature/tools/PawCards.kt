package com.hemanager.mobile.feature.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable
internal fun PawCreator(
    api: NativeApi, creator: JSONObject, grid: Boolean, favorite: Boolean,
    connected: Boolean, enabled: Boolean, toggle: () -> Unit, open: () -> Unit
) {
    val path = "/${encoded(creator.text("service"))}/${encoded(creator.text("creator_id"))}"
    val name = creator.text("creator_name").ifBlank { creator.text("creator_id") }
    Surface(onClick = open, enabled = enabled, color = ToolPalette.surface, shape = RoundedCornerShape(20.dp)) {
        Column {
            if (grid) Box(Modifier.fillMaxWidth().height(90.dp).background(Catalog.Paw.gradient)) {
                Icon(Icons.Outlined.Pets, null, Modifier.align(Alignment.CenterEnd).padding(end = 16.dp).size(60.dp),
                    tint = Color.White.copy(.18f))
                CollectionImage(api, "/external/pawchive/creator-image/banners$path", Modifier.matchParentSize())
            }
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(15.dp)).background(ToolPalette.accentSurface),
                    contentAlignment = Alignment.Center) {
                    Text(name.take(1).uppercase(), color = ToolPalette.accent, fontWeight = FontWeight.Bold)
                    CollectionImage(api, "/external/pawchive/creator-image/icons$path", Modifier.matchParentSize())
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                    Text(creator.text("service").replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall,
                        color = ToolPalette.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (connected) IconButton(onClick = toggle, enabled = enabled) {
                    Icon(if (favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                        if (favorite) "取消喜欢 $name" else "喜欢作者 $name",
                        tint = if (favorite) ToolPalette.rose else ToolPalette.secondaryText)
                }
            }
            if (grid) HorizontalDivider(color = ToolPalette.inset)
            Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp, top = if (grid) 10.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("浏览帖子", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = ToolPalette.accent)
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = ToolPalette.accent)
            }
        }
    }
}

@Composable
internal fun PawPost(
    api: NativeApi, post: JSONObject, grid: Boolean, selected: Boolean,
    enabled: Boolean, toggle: () -> Unit, open: () -> Unit
) {
    val ref = post.text("preview_ref").ifBlank { post.optJSONArray("attachments").objects()
        .firstOrNull { it.text("preview_ref").isNotBlank() }?.text("preview_ref").orEmpty() }
    Surface(onClick = open, enabled = enabled, shape = RoundedCornerShape(20.dp),
        color = if (selected) ToolPalette.accentSurface else ToolPalette.surface) {
        Column {
            if (grid && ref.isNotBlank()) {
                Box(Modifier.fillMaxWidth().aspectRatio(1.55f).background(ToolPalette.inset), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Collections, null, tint = ToolPalette.secondaryText)
                    CollectionImage(api, "/external/pawchive/media/${encoded(ref)}", Modifier.matchParentSize())
                }
            }
            Column(Modifier.padding(start = 14.dp, top = 14.dp, end = 8.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(post.text("title").ifBlank { "帖子" }, fontWeight = FontWeight.Bold, maxLines = 3,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Text(listOf(post.text("creator_name"), post.text("published_at").take(10)).filter { it.isNotBlank() }
                    .joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = ToolPalette.secondaryText)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("打开附件", style = MaterialTheme.typography.labelLarge, color = ToolPalette.accent)
                    Text("  ${post.optInt("reported_attachment_count")}", Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium, color = ToolPalette.secondaryText)
                    IconToggleButton(checked = selected, enabled = enabled, onCheckedChange = { toggle() }) {
                        Icon(if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                            "选择下载 ${post.text("title")}")
                    }
                }
            }
        }
    }
}
