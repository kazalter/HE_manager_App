package com.hemanager.mobile.feature.settings

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import com.hemanager.mobile.data.AppThemeMode
import com.hemanager.mobile.data.HePrefs
import com.hemanager.mobile.player.data.PlayerPreferences
import com.hemanager.mobile.ui.components.LocalCoverImageLoader
import com.hemanager.mobile.ui.theme.GeistMono
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsScreen(
    serverUrl: String,
    serverHistory: List<String>,
    onBack: () -> Unit,
    onSwitchServer: (String) -> Unit,
    onLogout: () -> Unit,
    themeMode: AppThemeMode,
    onThemeModeChange: (AppThemeMode) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val coverImageLoader = LocalCoverImageLoader.current
    val prefs = remember { HePrefs(context) }
    val playerPrefs = remember { PlayerPreferences(context) }
    val scope = rememberCoroutineScope()
    val versionName = remember { appVersionName(context) }
    val packageName = remember { context.packageName }

    var galleryColumns by remember {
        mutableIntStateOf(prefs.galleryColumns.coerceIn(3, 7))
    }
    var coverCacheSizeMb by remember {
        mutableIntStateOf(prefs.coverCacheSizeMb)
    }
    var clearingCache by remember { mutableStateOf(false) }

    val speed by playerPrefs.speed.collectAsState(initial = 1.0f)
    val subtitlesEnabled by playerPrefs.subtitlesEnabled.collectAsState(initial = true)
    val servers = remember(serverUrl, serverHistory) {
        buildList {
            if (serverUrl.isNotBlank()) add(serverUrl)
            serverHistory.forEach { value ->
                val normalized = value.trim()
                if (normalized.isNotBlank() && normalized !in this) add(normalized)
            }
        }
    }

    BackHandler(onBack = onBack)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = colors.onSurface)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("设置", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = colors.onSurface)
                    Text(
                        text = "本机偏好与连接配置",
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text("v$versionName", modifier = Modifier.widthIn(max = 100.dp), color = colors.primary,
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            SettingsGroup(title = "外观", icon = Icons.Default.Palette) {
                Text("主题模式", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(AppThemeMode.SYSTEM to "跟随系统", AppThemeMode.LIGHT to "浅色", AppThemeMode.DARK to "深色")
                        .forEach { (mode, label) ->
                            ThemeModeOption(label, selected = themeMode == mode, onClick = { onThemeModeChange(mode) })
                        }
                }
            }

            SettingsGroup(title = "显示", icon = Icons.Default.Storage) {
                SettingCaption(
                    title = "图廊默认列数",
                    value = "$galleryColumns 列",
                    description = "影响图片图廊进入时的初始密度，仍可用双指缩放临时调整。"
                )
                Slider(
                    value = galleryColumns.toFloat(),
                    onValueChange = { value ->
                        val next = value.roundToInt().coerceIn(3, 7)
                        galleryColumns = next
                        prefs.galleryColumns = next
                    },
                    valueRange = 3f..7f,
                    steps = 3,
                )
            }

            SettingsGroup(title = "缓存", icon = Icons.Default.Storage) {
                SettingCaption(
                    title = "封面磁盘缓存上限",
                    value = "$coverCacheSizeMb MB",
                    description = "新上限会在下次重新启动 App 后应用；清理缓存会立即执行。"
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(128, 256, 512).forEach { size ->
                        FilterChip(
                            label = { Text("$size MB") },
                            selected = coverCacheSizeMb == size,
                            onClick = {
                                coverCacheSizeMb = size
                                prefs.coverCacheSizeMb = size
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
                OutlinedButton(
                    onClick = clearCache@ {
                        if (clearingCache) return@clearCache
                        clearingCache = true
                        scope.launch {
                            val success = withContext(Dispatchers.IO) {
                                clearCoverCache(coverImageLoader)
                            }
                            clearingCache = false
                            Toast.makeText(
                                context,
                                if (success) "封面缓存已清理" else "封面缓存清理失败",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    enabled = !clearingCache,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.Delete, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (clearingCache) "清理中" else "清理封面缓存")
                }
            }

            SettingsGroup(title = "连接", icon = Icons.Default.CheckCircle) {
                SettingCaption(
                    title = "当前服务器",
                    value = serverUrl,
                    description = "切换到其他历史服务器会回到登录页，避免复用不匹配的 token。"
                )
                if (servers.isEmpty()) {
                    Text(
                        text = "暂无服务器历史",
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        servers.forEach { server ->
                            ServerOptionRow(
                                server = server,
                                active = server == serverUrl,
                                onClick = {
                                    if (server != serverUrl) onSwitchServer(server)
                                }
                            )
                        }
                    }
                }
            }

            SettingsGroup(title = "播放", icon = Icons.Default.Speed) {
                SettingCaption(
                    title = "默认播放速度",
                    value = formatSpeed(speed),
                    description = "视频播放器会沿用这里保存的速度偏好。"
                )
                Slider(
                    value = speed.coerceIn(0.5f, 2.0f),
                    onValueChange = { value ->
                        val snapped = (value * 4f).roundToInt() / 4f
                        scope.launch {
                            playerPrefs.setSpeed(snapped.coerceIn(0.5f, 2.0f))
                        }
                    },
                    valueRange = 0.5f..2.0f,
                    steps = 5,
                )
                ToggleRow(
                    icon = Icons.Default.Subtitles,
                    title = "默认启用字幕",
                    checked = subtitlesEnabled,
                    onCheckedChange = { enabled ->
                        scope.launch { playerPrefs.setSubtitlesEnabled(enabled) }
                    }
                )
            }

            SettingsGroup(title = "关于", icon = Icons.AutoMirrored.Filled.ExitToApp) {
                SettingCaption(
                    title = "HE Manager Android",
                    value = "v$versionName",
                    description = "包名 $packageName"
                )
                FilledTonalButton(
                    onClick = onLogout,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ExitToApp, null)
                    Spacer(Modifier.width(8.dp))
                    Text("退出登录")
                }
            }
        }
    }
}

@Composable
private fun ThemeModeOption(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.primaryContainer else colors.surface)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = "主题：$label" }
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.size(24.dp))
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            color = if (selected) colors.onPrimaryContainer else colors.onSurface)
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = colors.surface,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = colors.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            content()
        }
    }
}

@Composable
private fun SettingCaption(
    title: String,
    value: String,
    description: String,
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = colors.onSurface, style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold)
        Text(value, color = colors.primary, fontFamily = GeistMono,
            style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            text = description,
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun ServerOptionRow(
    server: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = if (active) colors.primaryContainer else colors.surface,
        border = BorderStroke(1.dp, if (active) colors.primary else colors.outlineVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .selectable(selected = active, enabled = !active, role = Role.RadioButton, onClick = onClick)
                .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(server, modifier = Modifier.weight(1f),
                color = if (active) colors.onPrimaryContainer else colors.onSurface,
                fontFamily = GeistMono, style = MaterialTheme.typography.bodySmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (active) {
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Default.CheckCircle, "当前服务器", tint = colors.primary, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun ToggleRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 48.dp)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = title,
            color = colors.onSurface,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = null,
        )
    }
}

@OptIn(coil.annotation.ExperimentalCoilApi::class)
private fun clearCoverCache(imageLoader: ImageLoader): Boolean = runCatching {
    imageLoader.memoryCache?.clear()
    imageLoader.diskCache?.clear()
}.isSuccess

private fun formatSpeed(speed: Float): String {
    return String.format(Locale.ROOT, "%.2fx", speed)
}

private fun appVersionName(context: Context): String {
    return runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.1.0"
    }.getOrDefault("0.1.0")
}
