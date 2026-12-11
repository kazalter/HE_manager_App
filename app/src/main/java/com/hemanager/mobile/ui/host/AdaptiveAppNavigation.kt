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
import com.hemanager.mobile.ui.theme.HeColors

private val destinations = listOf(
    "媒体库" to Icons.Outlined.VideoLibrary,
    "创作者" to Icons.Outlined.People,
    "工具" to Icons.Outlined.Widgets,
    "设置" to Icons.Outlined.Settings,
)

@Composable
internal fun AdaptiveAppNavigation(
    tab: Int,
    onSelect: (Int) -> Unit,
    showBottomBar: Boolean,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(
        WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    )) {
        val wide = maxWidth >= 600.dp
        Row(Modifier.fillMaxSize()) {
            if (wide) {
                NavigationRail(containerColor = HeColors.Void) {
                    Column(Modifier.verticalScroll(rememberScrollState()),
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                        Text("HE", modifier = Modifier.padding(vertical = 18.dp),
                            color = HeColors.Yellow, fontWeight = FontWeight.Black,
                            style = MaterialTheme.typography.headlineSmall)
                        destinations.forEachIndexed { index, (label, icon) ->
                            NavigationRailItem(selected = tab == index, onClick = { onSelect(index) },
                                icon = { Icon(icon, null) }, label = { Text(label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = HeColors.OnYellow, indicatorColor = HeColors.Yellow,
                                    unselectedIconColor = HeColors.OpWhiteSoft))
                        }
                    }
                }
                VerticalDivider(color = HeColors.Hairline)
            }
            Column(Modifier.weight(1f)) {
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) { content() }
                if (!wide && showBottomBar) NavigationBar(containerColor = HeColors.Void) {
                    destinations.forEachIndexed { index, (label, icon) ->
                        NavigationBarItem(selected = tab == index, onClick = { onSelect(index) },
                            icon = { Icon(icon, null) }, label = { Text(label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = HeColors.OnYellow, indicatorColor = HeColors.Yellow,
                                selectedTextColor = HeColors.OpWhite, unselectedIconColor = HeColors.OpWhiteSoft))
                    }
                }
            }
        }
    }
}
