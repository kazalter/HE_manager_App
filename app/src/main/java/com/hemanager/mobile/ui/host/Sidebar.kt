package com.hemanager.mobile.ui.host

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun SidebarHeading(text: String, compact: Boolean = false) {
    Text(text, Modifier.padding(start = 12.dp, top = if (compact) 10.dp else 17.dp,
        bottom = if (compact) 4.dp else 7.dp).semantics { heading() },
        fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** One selection per destination group. An optional filter can also be turned off. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SidebarRow(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.primary,
    iconBrush: Brush? = null,
    count: Int? = null,
    toggle: Boolean = false,
    revealSelected: Boolean = false,
    compact: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val highlight by animateColorAsState(
        if (selected) colors.primaryContainer else Color.Transparent, tween(160), label = "sidebarSelection"
    )
    val reveal = remember { BringIntoViewRequester() }
    if (revealSelected && selected) LaunchedEffect(Unit) {
        withFrameNanos { }
        reveal.bringIntoView()
    }
    val action = if (toggle) Modifier.toggleable(selected, role = Role.Checkbox) { onClick() }
        else Modifier.selectable(selected, role = Role.Tab, onClick = onClick)
    Row(Modifier.fillMaxWidth().bringIntoViewRequester(reveal)
        .clip(RoundedCornerShape(18.dp)).background(highlight)
        .then(action).heightIn(min = if (compact) 54.dp else 60.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val tile = Modifier.size(37.dp).clip(RoundedCornerShape(12.dp))
        Box(when {
            iconBrush != null -> tile.background(iconBrush)
            selected -> tile.background(colors.primary)
            else -> tile.background(tint.copy(alpha = .12f))
        }, contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(23.dp), tint = when {
                iconBrush != null -> Color.White
                selected -> colors.onPrimary
                else -> tint
            })
        }
        Text(label, Modifier.weight(1f), fontSize = 17.sp, lineHeight = 23.sp,
            color = if (selected) colors.onPrimaryContainer else colors.onSurface,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (selected && count != null) {
            Text(count.toString(), Modifier.background(colors.surface.copy(alpha = .72f), CircleShape)
                .padding(horizontal = 10.dp, vertical = 3.dp),
                color = colors.primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        } else if (selected && !revealSelected) {
            Icon(Icons.Rounded.Check, null, Modifier.size(21.dp), tint = colors.primary)
        }
    }
}
