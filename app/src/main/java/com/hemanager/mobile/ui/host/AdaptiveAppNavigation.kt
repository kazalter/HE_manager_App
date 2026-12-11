package com.hemanager.mobile.ui.host

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hemanager.mobile.ui.theme.ArchiveMark

private val destinations = listOf(
    "媒体库" to Icons.Outlined.VideoLibrary,
    "发现" to Icons.Outlined.Explore,
    "收藏" to Icons.Outlined.FavoriteBorder,
    "更多" to Icons.Outlined.MoreHoriz,
)

@Composable
internal fun AdaptiveAppNavigation(
    tab: Int,
    onSelect: (Int) -> Unit,
    showBottomBar: Boolean,
    snackbarHost: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(
        WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    )) {
        val wide = maxWidth >= 600.dp
        Row(Modifier.fillMaxSize()) {
            if (wide) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.verticalScroll(rememberScrollState()),
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                        ArchiveMark(Modifier.padding(vertical = 16.dp).size(38.dp))
                        destinations.forEachIndexed { index, (label, icon) ->
                            NavigationRailItem(selected = tab == index, onClick = { onSelect(index) },
                                icon = { Icon(icon, null) }, label = { Text(label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary, indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant))
                        }
                    }
                }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            Column(Modifier.weight(1f)) {
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                    content()
                    Box(Modifier.align(androidx.compose.ui.Alignment.BottomCenter).fillMaxWidth()) { snackbarHost() }
                }
                if (!wide && showBottomBar) NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    destinations.forEachIndexed { index, (label, icon) ->
                        NavigationBarItem(selected = tab == index, onClick = { onSelect(index) },
                            icon = { Icon(icon, null) }, label = { Text(label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary, indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.primary, unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant))
                    }
                }
            }
        }
    }
}
