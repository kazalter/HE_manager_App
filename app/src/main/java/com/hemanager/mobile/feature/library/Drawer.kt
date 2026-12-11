package com.hemanager.mobile.feature.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hemanager.mobile.ui.theme.HeColors

@Composable
internal fun AppDrawerV2(
    serverUrl: String,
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
    onLogout: () -> Unit
) {
    ModalDrawerSheet(modifier = Modifier.width(320.dp), drawerContainerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("媒体库", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall)
            Text(serverHostV2(serverUrl), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            filters.forEach { filter ->
                val active = selectedValue == filter.value
                NavigationDrawerItem(
                    label = { Text(if (filter.value.isBlank()) "全部媒体" else filter.label) },
                    selected = active, onClick = { onSelected(filter.value) },
                    badge = if (active && totalCount != null) ({ Text(totalCount.toString()) }) else null,
                    icon = {
                        val icon = when (filter.value) {
                            "video" -> Icons.Outlined.Movie
                            "manga" -> Icons.AutoMirrored.Outlined.MenuBook
                            "image" -> Icons.Outlined.PhotoLibrary
                            "audio" -> Icons.Outlined.Headphones
                            else -> Icons.Outlined.VideoLibrary
                        }
                        Icon(icon, null)
                    },
                )
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            for ((value, label) in listOf("viewing" to "继续观看", "favorite" to "收藏夹", "viewed" to "已看完")) {
                NavigationDrawerItem(label = { Text(label) }, selected = selectedStatusValue == value,
                    onClick = { onStatusSelected(if (value == selectedStatusValue) "" else value) })
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onOpenCreators) { Text("创作者") }
                TextButton(onClick = onSettings) { Text("设置") }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onRefresh, enabled = !loading) { Text(if (loading) "正在刷新" else "刷新媒体库") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onLogout) { Text("退出登录", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
