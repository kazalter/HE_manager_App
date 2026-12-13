package com.hemanager.mobile.ui.host

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hemanager.mobile.ui.theme.ArchiveMark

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
private fun TabletNavigation(tab: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale
    val width = (98 + ((scale - 1) * 44).coerceIn(0f, 22f)).dp
    val backdrop = Brush.verticalGradient(listOf(colors.surface, colors.surfaceContainerLow))
    BoxWithConstraints(Modifier.width(width).fillMaxHeight().background(backdrop)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))) {
        val compact = maxHeight < 485.dp
        val height = maxHeight
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = height)
            .padding(horizontal = 8.dp, vertical = if (compact) 6.dp else 16.dp).selectableGroup(),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (!compact) {
                ArchiveMark(Modifier.padding(top = 6.dp, bottom = 22.dp).size(50.dp))
                HorizontalDivider(Modifier.width(36.dp), color = colors.outlineVariant)
                Spacer(Modifier.height(20.dp))
            }
            destinations.forEachIndexed { index, (label, icon) ->
                if (index == destinations.lastIndex && !compact) {
                    Spacer(Modifier.weight(1f))
                    HorizontalDivider(Modifier.padding(vertical = 14.dp).width(36.dp), color = colors.outlineVariant)
                }
                val active = tab == index
                val surface by animateColorAsState(if (active) colors.primaryContainer else Color.Transparent,
                    tween(180), label = "railSurface")
                val ink by animateColorAsState(if (active) colors.primary else colors.onSurfaceVariant,
                    tween(160), label = "railInk")
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(surface)
                    .selectable(active, role = Role.Tab, onClick = { onSelect(index) })
                    .heightIn(min = if (compact) 65.dp else 84.dp), contentAlignment = Alignment.Center) {
                    if (active) Box(Modifier.align(Alignment.CenterStart).size(4.dp, 28.dp)
                        .background(colors.primary, CircleShape))
                    Column(Modifier.padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 6.dp)) {
                        Icon(if (active) activeIcons[index] else icon, null,
                            Modifier.size(if (compact) 27.dp else 31.dp), tint = ink)
                        Text(label, fontSize = 15.sp, lineHeight = 20.sp, color = ink, textAlign = TextAlign.Center,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                    }
                }
                if (index != destinations.lastIndex) Spacer(Modifier.height(if (compact) 3.dp else 8.dp))
            }
        }
    }
}
