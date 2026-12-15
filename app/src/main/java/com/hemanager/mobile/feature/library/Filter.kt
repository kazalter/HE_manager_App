package com.hemanager.mobile.feature.library

// Library 顶部 header + 搜索过滤面板 + 底部 sheet + 视图模式切换。
// 包括 LibraryHeaderV2, SearchAndFilterPanelV2, FilterBottomSheetV2,
// 视图切换及筛选选项。

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material3.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List

@Composable
internal fun LibraryHeaderV2(
    loading: Boolean,
    viewMode: LibraryViewMode,
    galleryMode: Boolean = false,
    onViewModeSelected: (LibraryViewMode) -> Unit,
    onMenu: () -> Unit,
    onRefresh: () -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("HE Manager", color = com.hemanager.mobile.ui.theme.HeColors.Yellow,
                style = MaterialTheme.typography.labelMedium)
            Text(if (galleryMode) "图片库" else "媒体库", color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineMedium)
        }
        if (!galleryMode) ViewModeIconButtonV2(viewMode, onViewModeSelected)
        IconButton(onClick = onRefresh, enabled = !loading) {
            if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Icon(Icons.Default.Refresh, "刷新")
        }
        IconButton(onClick = onMenu) { Icon(Icons.Default.Menu, "打开侧边栏") }
    }
}

@Composable
internal fun ViewModeIconButtonV2(
    viewMode: LibraryViewMode,
    onSelect: (LibraryViewMode) -> Unit
) {
    val ordered = LibraryViewMode.entries
    var menuOpen by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menuOpen = true }) {
            Icon(viewModeIconV2(viewMode), "切换视图：${viewModeLabelV2(viewMode)}")
        }
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false }
        ) {
            ordered.forEach { mode ->
                DropdownMenuItem(
                    text = {
                        Text(
                            viewModeLabelV2(mode),
                            fontFamily = com.hemanager.mobile.ui.theme.NotoSansSC,
                            fontWeight = if (mode == viewMode) FontWeight.Bold else FontWeight.Medium,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            viewModeIconV2(mode),
                            contentDescription = null,
                            tint = if (mode == viewMode) MaterialTheme.colorScheme.primary
                                   else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = {
                        menuOpen = false
                        onSelect(mode)
                    }
                )
            }
        }
    }
}

@Composable
internal fun LibraryColumnsButton(
    columns: Int,
    options: IntRange,
    detailMode: Boolean,
    onColumnsSelected: (Int) -> Unit,
    onDetailSelected: (() -> Unit)?,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }, enabled = enabled,
            contentPadding = PaddingValues(horizontal = 10.dp),
            modifier = Modifier.heightIn(min = 48.dp).semantics {
                contentDescription = "封面列数"
                stateDescription = if (detailMode) "详细列表" else "当前${columns}列"
            }) {
            Text(if (detailMode) "列表" else "${columns}列", maxLines = 1)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { count ->
                val selected = !detailMode && count == columns
                DropdownMenuItem(
                    text = { Text("${count}列", fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) },
                    leadingIcon = { Icon(if (selected) Icons.Default.Check else Icons.Default.GridView, null) },
                    onClick = { expanded = false; onColumnsSelected(count) },
                )
            }
            if (onDetailSelected != null) {
                HorizontalDivider()
                DropdownMenuItem(text = { Text("详细列表") },
                    leadingIcon = { Icon(if (detailMode) Icons.Default.Check else Icons.AutoMirrored.Filled.ViewList, null) },
                    onClick = { expanded = false; onDetailSelected() })
            }
        }
    }
}

internal fun viewModeIconV2(mode: LibraryViewMode) = when (mode) {
    LibraryViewMode.Large -> Icons.Default.ViewModule
    LibraryViewMode.Grid -> Icons.Default.GridView
    LibraryViewMode.Detail -> Icons.AutoMirrored.Filled.ViewList
}

internal fun viewModeLabelV2(mode: LibraryViewMode) = when (mode) {
    LibraryViewMode.Large -> "大图"
    LibraryViewMode.Grid -> "网格"
    LibraryViewMode.Detail -> "详细"
}

@Composable
internal fun SearchAndFilterPanelV2(
    search: String,
    onSearchChange: (String) -> Unit,
    filters: List<FilterOption>,
    selectedValue: String,
    onSelected: (String) -> Unit,
    statusFilters: List<FilterOption>,
    selectedStatusValue: String,
    onStatusSelected: (String) -> Unit,
    onOpenFilters: () -> Unit,
    onSearchFocused: () -> Unit = {}
) {
    val focusManager = LocalFocusManager.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = search, onValueChange = onSearchChange, singleLine = true,
                modifier = Modifier.weight(1f).onFocusChanged { if (it.isFocused) onSearchFocused() },
                shape = RoundedCornerShape(18.dp),
                placeholder = { Text("搜索作品标题", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = if (search.isBlank()) null else {
                    { IconButton(onClick = { onSearchChange("") }) { Icon(Icons.Default.Close, "清除搜索") } }
                },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
            )
            IconButton(onClick = onOpenFilters) { Icon(Icons.Default.Tune, "全部筛选与排序") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            filters.forEach { filter ->
                FilterChip(selected = selectedValue == filter.value, onClick = { onSelected(filter.value) },
                    label = { Text(filter.label) })
            }
            if (selectedStatusValue.isNotEmpty()) {
                InputChip(selected = true, onClick = { onStatusSelected("") },
                    label = { Text(statusFilters.firstOrNull { it.value == selectedStatusValue }?.label.orEmpty()) },
                    trailingIcon = { Icon(Icons.Default.Close, "清除状态筛选", Modifier.size(16.dp)) })
            }
        }
    }
}

// HE OP 筛选 sheet 选项常量（中文 only，按 spec 4 分区）
private data class FilterChipOpt(
    val value: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
)

private val FILTER_MEDIA_OPTS = listOf(
    FilterChipOpt("", "全部"),
    FilterChipOpt("video", "视频"),
    FilterChipOpt("manga", "漫画"),
    FilterChipOpt("image", "图片"),
    FilterChipOpt("audio", "音频"),
)
private val FILTER_STATUS_OPTS = listOf(
    FilterChipOpt("", "全部"),
    FilterChipOpt("viewing", "继续看"),
    FilterChipOpt("favorite", "收藏"),
    FilterChipOpt("viewed", "已看完"),
)
private val FILTER_SOURCE_OPTS = listOf(
    FilterChipOpt("all", "全部来源"),
    FilterChipOpt("local", "本地"),
    FilterChipOpt("x", "X"),
    FilterChipOpt("wnacg", "wnacg"),
    FilterChipOpt("asmr", "ASMR"),
    FilterChipOpt("bd2", "BD2"),
)
private val FILTER_SORT_OPTS = listOf(
    FilterChipOpt("added", "最近添加", Icons.Default.Add),
    FilterChipOpt("opened", "最近打开", Icons.Default.History),
    FilterChipOpt("rating", "评分", Icons.Default.Star),
    FilterChipOpt("name", "名称", Icons.AutoMirrored.Filled.List),
    FilterChipOpt("random", "随机漫游", Icons.Default.Shuffle),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FilterBottomSheetV2(
    mediaFilter: String,
    onMediaSelected: (String) -> Unit,
    statusFilter: String,
    onStatusSelected: (String) -> Unit,
    sourceFilter: String,
    onSourceSelected: (String) -> Unit,
    sortFilter: String,
    onSortSelected: (String) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("筛选与排序", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                TextButton(onClick = onReset) { Text("重置") }
            }
            FilterChoices("媒体类型", FILTER_MEDIA_OPTS, mediaFilter, onMediaSelected)
            FilterChoices("观看状态", FILTER_STATUS_OPTS, statusFilter, onStatusSelected)
            FilterChoices("来源", FILTER_SOURCE_OPTS, sourceFilter, onSourceSelected)
            FilterChoices("排序", FILTER_SORT_OPTS, sortFilter, onSortSelected)
            Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("完成") }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FilterChoices(title: String, options: List<FilterChipOpt>, value: String, select: (String) -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { opt ->
                FilterChip(selected = opt.value == value, onClick = { select(opt.value) },
                    leadingIcon = if (opt.value == "random" && opt.icon != null) {
                        { Icon(opt.icon, null, Modifier.size(17.dp)) }
                    } else null,
                    label = { Text(opt.label) })
            }
        }
    }
}
