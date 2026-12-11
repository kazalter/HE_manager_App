package com.hemanager.mobile.feature.library

// Library 顶部 header + 搜索过滤面板 + 底部 sheet + 视图模式切换。
// 包括 LibraryHeaderV2, SearchAndFilterPanelV2, FilterBottomSheetV2,
// 视图切换及筛选选项。

import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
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
                            tint = if (mode == viewMode) com.hemanager.mobile.ui.theme.HeColors.Yellow
                                   else com.hemanager.mobile.ui.theme.HeColors.OpWhiteSoft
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = com.hemanager.mobile.ui.theme.HeColors.Ink,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        scrimColor = Color.Black.copy(alpha = 0.7f),
        dragHandle = null,
        tonalElevation = 0.dp,
    ) {
        Box {
            // 顶部 3dp 黄色装饰条 (25%~70% 横向)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(
                        brush = Brush.horizontalGradient(
                            0f    to Color.Transparent,
                            0.25f to Color.Transparent,
                            0.25f to com.hemanager.mobile.ui.theme.HeColors.Yellow,
                            0.70f to com.hemanager.mobile.ui.theme.HeColors.Yellow,
                            0.70f to Color.Transparent,
                            1f    to Color.Transparent,
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 28.dp),
            ) {
                // 居中 handle
                Box(
                    Modifier
                        .padding(top = 10.dp, bottom = 18.dp)
                        .align(Alignment.CenterHorizontally)
                        .size(width = 44.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(com.hemanager.mobile.ui.theme.HeColors.HairlineHi)
                )

                // Header: // 筛选 + 重置
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 24.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    com.hemanager.mobile.ui.op.Slash(cn = "筛选与排序", en = "FILTER", fontSize = 14.sp)
                    Text(
                        "重置",
                        color = com.hemanager.mobile.ui.theme.HeColors.Yellow,
                        fontFamily = com.hemanager.mobile.ui.theme.NotoSansSC,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        letterSpacing = 0.5.sp,
                        modifier = Modifier
                            .clickable(onClick = onReset)
                            .padding(8.dp),
                    )
                }

                // 1. 媒体类型
                FilterSection("媒体类型") {
                    FILTER_MEDIA_OPTS.forEach { o ->
                        com.hemanager.mobile.ui.op.FilterTab(
                            label = o.label,
                            en = null,
                            active = mediaFilter == o.value,
                            onClick = { onMediaSelected(o.value) },
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))

                // 2. 观看状态
                FilterSection("观看状态") {
                    FILTER_STATUS_OPTS.forEach { o ->
                        com.hemanager.mobile.ui.op.FilterTab(
                            label = o.label,
                            en = null,
                            active = statusFilter == o.value,
                            onClick = { onStatusSelected(o.value) },
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))

                // 3. 来源
                FilterSection("来源") {
                    FILTER_SOURCE_OPTS.forEach { o ->
                        com.hemanager.mobile.ui.op.FilterTab(
                            label = o.label,
                            en = null,
                            active = sourceFilter == o.value,
                            onClick = { onSourceSelected(o.value) },
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))

                // 4. 排序（带 icon）
                FilterSection("排序") {
                    FILTER_SORT_OPTS.forEach { o ->
                        SortChipV2(
                            label = o.label,
                            icon = o.icon!!,
                            active = sortFilter == o.value,
                            onClick = { onSortSelected(o.value) },
                        )
                    }
                }

                Spacer(Modifier.height(24.dp))

                // 应用 CTA
                com.hemanager.mobile.ui.op.YellowCTA(
                    text = "应用 · APPLY",
                    onClick = onDismiss,
                    icon = Icons.AutoMirrored.Filled.ArrowForward,
                    size = com.hemanager.mobile.ui.op.CtaSize.Large,
                    fullWidth = true,
                )
            }
        }
    }
}

/** 分区容器 — // 小标题 + 横滑 chip Row */
@Composable
private fun FilterSection(title: String, content: @Composable RowScope.() -> Unit) {
    Column {
        com.hemanager.mobile.ui.op.Slash(cn = title, en = null, fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** SortChip — FilterTab 的带 icon 变体，仅用于排序分区 */
@Composable
private fun SortChipV2(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
    val tint = if (active) com.hemanager.mobile.ui.theme.HeColors.OnYellow
               else com.hemanager.mobile.ui.theme.HeColors.OpWhiteSoft
    Row(
        modifier = modifier
            .clip(shape)
            .then(
                if (active) Modifier.background(com.hemanager.mobile.ui.theme.HeColors.Yellow)
                else Modifier
                    .background(com.hemanager.mobile.ui.theme.HeColors.Panel.copy(alpha = 0.65f))
                    .border(1.dp, com.hemanager.mobile.ui.theme.HeColors.HairlineMid, shape)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            color = if (active) com.hemanager.mobile.ui.theme.HeColors.OnYellow
                    else com.hemanager.mobile.ui.theme.HeColors.OpWhite,
            fontFamily = com.hemanager.mobile.ui.theme.NotoSansSC,
            fontWeight = FontWeight.Bold,
            fontSize = 13.5.sp,
            maxLines = 1,
        )
    }
}
