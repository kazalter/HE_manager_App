package com.hemanager.mobile.ui.theme

import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.hemanager.mobile.R
import com.hemanager.mobile.data.AppThemeMode

private val day = lightColorScheme(
    primary = Color(0xFF5946B9), onPrimary = Color.White,
    primaryContainer = Color(0xFFE9E4FF), onPrimaryContainer = Color(0xFF392778),
    secondaryContainer = Color(0xFFECE8F7), onSecondaryContainer = Color(0xFF443C59),
    background = Color(0xFFF5F4F8), onBackground = Color(0xFF201D29),
    surface = Color.White, onSurface = Color(0xFF201D29),
    surfaceVariant = Color(0xFFF0EEF5), onSurfaceVariant = Color(0xFF655F70),
    outlineVariant = Color(0xFFDFDBE5), outline = Color(0xFF797283),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFBF9FF),
    surfaceContainer = Color(0xFFF2EFF9), surfaceContainerHigh = Color(0xFFECE9F5),
    surfaceContainerHighest = Color(0xFFE7E4F0), surfaceTint = Color(0xFF5946B9),
)
private val night = darkColorScheme(
    primary = Color(0xFFC4B6FF), onPrimary = Color(0xFF312459),
    primaryContainer = Color(0xFF40335E), onPrimaryContainer = Color(0xFFE8DFFF),
    background = Color(0xFF131218), onBackground = Color(0xFFF4F0FA),
    surface = Color(0xFF211F29), onSurface = Color(0xFFF4F0FA),
    surfaceVariant = Color(0xFF302D39), onSurfaceVariant = Color(0xFFC4BDCF),
    outlineVariant = Color(0xFF423D4C), outline = Color(0xFF938D9F),
    surfaceContainerLowest = Color(0xFF100F14), surfaceContainerLow = Color(0xFF1C1A22),
    surfaceContainer = Color(0xFF24212C), surfaceContainerHigh = Color(0xFF2C2935),
    surfaceContainerHighest = Color(0xFF373340), surfaceTint = Color(0xFFC4B6FF),
)
@Composable
internal fun ArchiveTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    MaterialTheme(colorScheme = if (themeMode.isDark(isSystemInDarkTheme())) night else day, content = content)
}

@Composable
internal fun ArchiveMark(modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.he_archive_mark), null, modifier.clip(RoundedCornerShape(24)))
}

@Composable
internal fun DarkToolTheme(content: @Composable () -> Unit) {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(view) {
        val window = (view.context as? android.app.Activity)?.window
        val controller = window?.let { androidx.core.view.WindowInsetsControllerCompat(it, view) }
        val previousStatus = controller?.isAppearanceLightStatusBars
        val previousNavigation = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (previousStatus != null) controller.isAppearanceLightStatusBars = previousStatus
            if (previousNavigation != null) controller.isAppearanceLightNavigationBars = previousNavigation
        }
    }
    MaterialTheme(colorScheme = HeColorScheme, content = content)
}
