package com.hemanager.mobile.ui.host

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// Both tablet rails read the same flag. Resizing the existing WebView keeps its live model.
internal val LocalStageFullscreen = staticCompositionLocalOf { mutableStateOf(false) }

private val destinations = listOf(
    "媒体库" to Icons.Outlined.VideoLibrary,
    "发现" to Icons.Outlined.Explore,
    "收藏" to Icons.Outlined.FavoriteBorder,
    "更多" to Icons.Outlined.Widgets,
)

private val activeIcons = listOf(Icons.Filled.VideoLibrary, Icons.Filled.Explore, Icons.Filled.Favorite, Icons.Filled.Widgets)

@Composable
internal fun AdaptiveAppNavigation(
    tab: Int,
    onSelect: (Int) -> Unit,
    showBottomBar: Boolean,
    snackbarHost: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val fullscreen = remember { mutableStateOf(false) }
    val host = LocalHostUiController.current
    LaunchedEffect(host, fullscreen.value) { host.setWebStageFullscreen(fullscreen.value) }
    DisposableEffect(host) { onDispose { if (fullscreen.value) host.setWebStageFullscreen(false) } }
    CompositionLocalProvider(LocalStageFullscreen provides fullscreen) {
        val insets = if (fullscreen.value) Modifier else Modifier.windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
        )
        BoxWithConstraints(Modifier.fillMaxSize().then(insets)) {
            val wide = maxWidth >= 600.dp
            Row(Modifier.fillMaxSize()) {
                if (wide && !fullscreen.value) {
                    TabletNavigation(tab, onSelect)
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                Column(Modifier.weight(1f)) {
                    Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                        content()
                        if (!fullscreen.value) Box(Modifier.align(androidx.compose.ui.Alignment.BottomCenter).fillMaxWidth()) { snackbarHost() }
                    }
                    if (!fullscreen.value && !wide && showBottomBar) NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                        destinations.forEachIndexed { index, (label, icon) ->
                            NavigationBarItem(selected = tab == index, onClick = { onSelect(index) },
                                icon = { Icon(if (index == tab) activeIcons[index] else icon, null) },
                                    label = { Text(label, fontWeight = if (index == tab) FontWeight.Bold else FontWeight.Medium) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary, indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary, unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant))
                        }
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun TabletNavigation(tab: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.width(64.dp).fillMaxHeight().background(colors.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.systemBarsIgnoringVisibility).only(WindowInsetsSides.Vertical))
            .verticalScroll(rememberScrollState()).selectableGroup().padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Bottom),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        destinations.forEachIndexed { index, (label, icon) ->
            val active = tab == index
            val surface by animateColorAsState(
                if (active) colors.primaryContainer else Color.Transparent, tween(160), label = "railSurface"
            )
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(surface)
                    .selectable(active, role = Role.Tab, onClick = { onSelect(index) }),
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (active) activeIcons[index] else icon, contentDescription = label,
                    modifier = Modifier.size(22.dp), tint = if (active) colors.primary else colors.onSurfaceVariant)
            }
        }
    }
}
