package com.hemanager.mobile.ui.host

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hemanager.mobile.ui.theme.HeShapes
import kotlin.math.abs

internal fun pageCount(total: Int, size: Int): Int = if (total <= 0) 1 else 1 + (total - 1) / size

internal fun pageIndex(text: String, count: Int): Int? =
    text.toIntOrNull()?.takeIf { it in 1..count }?.minus(1)

/** Only the controls intercept taps over the scrolling content. */
@Composable
internal fun PagedViewport(
    modifier: Modifier = Modifier, pagination: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(modifier) {
        content()
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)) { pagination() }
    }
}

/** The public page index is zero-based. All text, including the keyboard input, is one-based. */
@Composable
internal fun PageNavigator(page: Int, total: Int, size: Int, enabled: Boolean = true, onPage: (Int) -> Unit) {
    val count = pageCount(total, size)
    if (count <= 1 && page == 0) return
    val current = page.coerceIn(0, count - 1)
    var show by rememberSaveable(page, count) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape, color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant), shadowElevation = 5.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PageArrow(previous = true, enabled = enabled && current > 0) { onPage(current - 1) }
            PagePill(current, count, enabled, Modifier.weight(1f, fill = false),
                onOpen = { show = true }, onPage = onPage)
            PageArrow(previous = false, enabled = enabled && current < count - 1) { onPage(current + 1) }
        }
    }
    if (show && enabled) PagePicker(current, count, { show = false }, onPage)
}

@Composable
private fun PageArrow(previous: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    IconButton(onClick, enabled = enabled) {
        Icon(
            if (previous) Icons.Rounded.ChevronLeft else Icons.Rounded.ChevronRight,
            if (previous) "上一页" else "下一页",
            Modifier.size(38.dp)
                .background(if (enabled) colors.primaryContainer else colors.surfaceVariant, CircleShape)
                .padding(6.dp),
            tint = if (enabled) colors.onPrimaryContainer else colors.onSurface.copy(alpha = .32f),
        )
    }
}

@Composable
private fun PagePill(
    current: Int, count: Int, enabled: Boolean, modifier: Modifier,
    onOpen: () -> Unit, onPage: (Int) -> Unit,
) {
    val changePage by rememberUpdatedState(onPage)
    Row(modifier.sizeIn(minWidth = 92.dp, minHeight = 48.dp).clip(CircleShape)
        .pointerInput(current, count, enabled) {
            if (!enabled) return@pointerInput
            val threshold = 24.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                while (true) {
                    val move = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                    if (move.id != down.id || move.isConsumed) break
                    val delta = move.position - down.position
                    if (abs(delta.y) > viewConfiguration.touchSlop && abs(delta.y) > abs(delta.x)) break
                    if (abs(delta.x) >= threshold) {
                        move.consume()
                        val next = current + if (delta.x < 0) 1 else -1
                        if (next in 0 until count) changePage(next)
                        break
                    }
                    if (!move.pressed) break
                }
            }
        }
        .clickable(enabled = enabled, role = Role.Button, onClickLabel = "选择或输入页码", onClick = onOpen)
        .padding(start = 10.dp, end = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${current + 1} / $count", Modifier.weight(1f, fill = false),
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Icon(Icons.Rounded.ExpandMore, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun PagePicker(current: Int, count: Int, dismiss: () -> Unit, onPage: (Int) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    val target = pageIndex(input, count)
    fun pick(index: Int) {
        dismiss()
        if (index != current) onPage(index)
    }
    val colors = MaterialTheme.colorScheme
    val invalid = input.isNotEmpty() && target == null
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(16.dp).widthIn(max = 400.dp).fillMaxWidth(),
            shape = RoundedCornerShape(28.dp), color = colors.surface) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.GridView, null,
                        Modifier.size(44.dp).background(colors.primaryContainer, HeShapes.Button).padding(10.dp),
                        tint = colors.onPrimaryContainer)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("选择页码", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("当前第 ${current + 1} 页 · 共 $count 页", style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant)
                    }
                    IconButton(dismiss) { Icon(Icons.Rounded.Close, "关闭", tint = colors.onSurfaceVariant) }
                }
                PageGrid(current, count, ::pick)
                HorizontalDivider(color = colors.outlineVariant)
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(input, { if (it.length <= 10 && it.all(Char::isDigit)) input = it },
                            placeholder = { Text("输入页码", maxLines = 1) }, modifier = Modifier.weight(1f),
                            shape = HeShapes.Input, singleLine = true, isError = invalid,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { target?.let(::pick) }))
                        Button({ target?.let(::pick) }, enabled = target != null,
                            modifier = Modifier.heightIn(min = 56.dp), shape = HeShapes.Button,
                            contentPadding = PaddingValues(horizontal = 22.dp)) {
                            Text("跳转", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (invalid) Text("请输入 1 到 $count 之间的页码", Modifier.padding(top = 6.dp),
                        color = colors.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun PageGrid(current: Int, count: Int, pick: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val minWidth = with(LocalDensity.current) { maxOf(48.dp, (count.toString().length * 10).sp.toDp() + 16.dp) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = minOf(count, 5, ((maxWidth + 8.dp) / (minWidth + 8.dp)).toInt().coerceAtLeast(1))
        // Open near the current row, including the preceding row for context.
        val start = (current / columns - 1).coerceAtLeast(0) * columns
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns), state = rememberLazyGridState(start),
            modifier = Modifier.heightIn(max = 160.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(count) { index ->
                Surface(selected = index == current, onClick = { pick(index) },
                    shape = HeShapes.Button, color = if (index == current) colors.primary else colors.surfaceVariant,
                    contentColor = if (index == current) colors.onPrimary else colors.onSurface) {
                    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                        Text((index + 1).toString(), fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** For endpoints returning the entire collection, page after filtering and sorting. */
internal class LocalPages<T>(
    private val all: List<T>, private val size: Int, private val state: MutableIntState,
) {
    val total = all.size
    val page = state.intValue.coerceIn(0, pageCount(all.size, size) - 1)
    val offset = page * size
    val items = all.subList(offset, minOf(offset + size, all.size))

    @Composable
    fun Controls(enabled: Boolean = true, onChange: () -> Unit = {}) {
        PageNavigator(page, all.size, size, enabled) {
            state.intValue = it
            onChange()
        }
    }
}

@Composable
internal fun <T> rememberPages(
    entries: List<T>, resetKey: Any? = null, size: Int = 24, initial: Int = 0,
): LocalPages<T> {
    val index = rememberSaveable(resetKey) { mutableIntStateOf(initial) }
    val pages = LocalPages(entries, size, index)
    if (entries.isNotEmpty() && pages.page != index.intValue) {
        LaunchedEffect(pages.page) { index.intValue = pages.page }
    }
    return pages
}
