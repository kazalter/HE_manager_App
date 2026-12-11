package com.hemanager.mobile.feature.tools

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import com.hemanager.mobile.ui.theme.HeColors

/** Shared surfaces and contrast for library management, including the detail pane on tablets. */
internal object ToolPalette {
    val page @Composable get() = MaterialTheme.colorScheme.background
    val surface @Composable get() = MaterialTheme.colorScheme.surface
    val inset @Composable get() = MaterialTheme.colorScheme.surfaceVariant
    val text @Composable get() = MaterialTheme.colorScheme.onSurface
    val secondaryText @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val accent @Composable get() = MaterialTheme.colorScheme.primary
    val onAccent @Composable get() = MaterialTheme.colorScheme.onPrimary
    val accentSurface @Composable get() = MaterialTheme.colorScheme.primaryContainer
    val border @Composable get() = MaterialTheme.colorScheme.outlineVariant
    val error @Composable get() = MaterialTheme.colorScheme.error
    val panel @Composable get() = SolidColor(surface)
    val outline @Composable get() = SolidColor(border)
    private val light @Composable get() = page.luminance() > .5f
    val teal @Composable get() = if (light) Color(0xFF206B70) else HeColors.Cyan
    val green @Composable get() = if (light) Color(0xFF397043) else HeColors.MangaAccent
    val blue @Composable get() = if (light) Color(0xFF365E96) else HeColors.ImageAccent
    val gold @Composable get() = if (light) Color(0xFF80571F) else HeColors.VideoAccent
    val rose @Composable get() = if (light) Color(0xFF974759) else HeColors.StarAccent
    @Composable fun mediaAccent(type: String) = when (type) {
        "video" -> gold
        "manga" -> green
        "image" -> blue
        else -> accent
    }
}
