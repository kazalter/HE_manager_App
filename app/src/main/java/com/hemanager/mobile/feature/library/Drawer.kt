package com.hemanager.mobile.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hemanager.mobile.ui.host.SidebarHeading
import com.hemanager.mobile.ui.host.SidebarRow

@Composable
internal fun LibraryDrawer(
    width: Dp,
    serverUrl: String,
    favorites: Boolean,
    totalCount: Int?,
    filters: List<FilterOption>,
    selectedValue: String,
    selectedStatusValue: String,
    loading: Boolean,
    onSelected: (String) -> Unit,
    onStatusSelected: (String) -> Unit,
    onRefresh: () -> Unit,
    onSettings: () -> Unit,
    onOpenCreators: () -> Unit,
    onLogout: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .4f
    val server = remember(serverUrl) {
        val address = android.net.Uri.parse(serverUrl)
        address.host?.let { if (address.port > 0) "$it:${address.port}" else it } ?: "HE Manager"
    }
    var confirmLogout by rememberSaveable { mutableStateOf(false) }
    ModalDrawerSheet(modifier = Modifier.width(width), drawerContainerColor = colors.surface,
        drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val font = LocalDensity.current.fontScale
            val compact = maxHeight < (325 * font.coerceAtLeast(1f)).dp
            val scroll = rememberScrollState()
            val body = if (compact) Modifier.verticalScroll(scroll) else Modifier
            Column(Modifier.fillMaxSize().then(body)) {
                Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(
                    listOf(colors.primaryContainer.copy(alpha = .62f), colors.surface)))
                    .padding(start = 24.dp, end = 10.dp, top = 16.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(if (favorites) "我的收藏" else "媒体库", Modifier.semantics { heading() },
                            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(Icons.Outlined.Dns, null, Modifier.size(15.dp), tint = colors.onSurfaceVariant)
                            Text(server, fontSize = 13.sp, color = colors.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    IconButton(onClick = onRefresh, enabled = !loading) {
                        if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Outlined.Refresh, "刷新媒体库", tint = colors.primary)
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Outlined.Close, "关闭侧边栏",
                            Modifier.background(colors.surfaceVariant, CircleShape).padding(7.dp).size(20.dp))
                    }
                }
                val list = if (compact) Modifier else Modifier.weight(1f).verticalScroll(scroll)
                Column(list.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
                    SidebarHeading("媒体类型")
                    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        filters.forEach { filter ->
                            val (icon, tint) = when (filter.value) {
                                "video" -> Icons.Outlined.Movie to if (dark) Color(0xFFFFC184) else Color(0xFF9A4F00)
                                "manga" -> Icons.AutoMirrored.Outlined.MenuBook to if (dark) Color(0xFF8AD9B3) else Color(0xFF197452)
                                "image" -> Icons.Outlined.PhotoLibrary to if (dark) Color(0xFF8AD6F3) else Color(0xFF016991)
                                "audio" -> Icons.Outlined.Headphones to if (dark) Color(0xFFE9ADF3) else Color(0xFF9B4299)
                                else -> Icons.Outlined.GridView to colors.primary
                            }
                            SidebarRow(if (filter.value.isBlank()) "全部媒体" else filter.label, icon,
                                selectedValue == filter.value, { onSelected(filter.value) }, tint,
                                count = totalCount.takeUnless { loading })
                        }
                    }
                    SidebarHeading("浏览状态")
                    fun select(value: String) = onStatusSelected(if (value == selectedStatusValue) "" else value)
                    SidebarRow("继续观看", Icons.Outlined.History, selectedStatusValue == "viewing",
                        { select("viewing") }, toggle = true)
                    if (!favorites || selectedStatusValue == "favorite") {
                        SidebarRow("收藏夹", Icons.Outlined.FavoriteBorder, selectedStatusValue == "favorite",
                            { select("favorite") }, if (dark) Color(0xFFFFADB7) else Color(0xFFAB385D), toggle = true)
                    }
                    SidebarRow("已看完", Icons.Outlined.TaskAlt, selectedStatusValue == "viewed",
                        { select("viewed") }, if (dark) Color(0xFF8AD9B3) else Color(0xFF197452), toggle = true)
                }
                HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = colors.outlineVariant)
                val stackShortcuts = width < (160 + 112 * font).dp
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DrawerShortcut("创作者", Icons.Outlined.People, stackShortcuts, onOpenCreators)
                    DrawerShortcut("设置", Icons.Outlined.Settings, stackShortcuts, onSettings)
                    IconButton(onClick = { confirmLogout = true }) {
                        Icon(Icons.AutoMirrored.Outlined.Logout, "退出登录", tint = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (confirmLogout) AlertDialog(
        onDismissRequest = { confirmLogout = false },
        title = { Text("退出登录？") },
        text = { Text("退出后需要重新登录才能访问媒体库。") },
        confirmButton = {
            TextButton(onClick = { confirmLogout = false; onLogout() }) { Text("退出登录", color = colors.error) }
        },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("取消") } }
    )
}

@Composable
private fun RowScope.DrawerShortcut(label: String, icon: ImageVector, stacked: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, modifier = Modifier.weight(1f),
        shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerHigh) {
        val content: @Composable () -> Unit = {
            Icon(icon, null, Modifier.size(21.dp), tint = colors.primary)
            Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        if (stacked) {
            Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)) { content() }
        } else {
            Row(Modifier.heightIn(min = 52.dp).padding(6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) { content() }
        }
    }
}
