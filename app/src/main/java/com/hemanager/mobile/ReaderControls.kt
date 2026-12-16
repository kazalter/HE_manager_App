package com.hemanager.mobile

import android.content.Context
import android.view.View
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** The overlay never resizes the document. Page scrubbing commits once, on release. */
class ReaderControls(private val title: String, private val chapters: ReaderChapterSource?, private val actions: Actions) {
    interface Actions {
        fun back()
        fun mode(continuous: Boolean)
        fun jump(index: Int)
        fun chapter(book: Int, title: String, index: Int)
        fun resetZoom()
    }

    private var index by mutableIntStateOf(0)
    private var count by mutableIntStateOf(1)
    private var continuous by mutableStateOf(false)
    private var zoom by mutableFloatStateOf(1f)
    private var visible by mutableStateOf(false)
    private var revision by mutableIntStateOf(0)
    private var preview by mutableStateOf<Int?>(null)
    private val accent = Color(0xFFC5BBFF)
    private val ink = Color(0xFF241E42)

    fun create(context: Context): View = ComposeView(context).apply {
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = accent)) { Overlay() } }
    }

    fun update(page: Int, total: Int, scroll: Boolean, scale: Float) {
        index = page
        count = total.coerceAtLeast(1)
        continuous = scroll
        zoom = scale
    }

    fun show() { visible = true; revision++ }
    fun hide() { visible = false; preview = null }
    fun toggle() { if (visible) hide() else show() }

    @Composable
    private fun Overlay() {
        val timeout = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
            4200L, containsIcons = true, containsText = true, containsControls = true
        ) ?: 4200L
        var choosing by remember { mutableStateOf(false) }
        var directory by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        if (directory && chapters != null) ChapterDialog(chapters, index + 1,
            dismiss = { directory = false; show() },
            select = { row ->
                directory = false
                actions.chapter(row.book, row.volume, row.start - 1)
                show()
            })
        if (choosing) com.hemanager.mobile.ui.host.PagePicker(index, count, {
            choosing = false
            show()
        }, actions::jump)
        LaunchedEffect(visible, revision, preview, timeout, choosing, directory) {
            if (visible && preview == null && !choosing && !directory) {
                delay(timeout)
                hide()
            }
        }
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(visible, modifier = Modifier.align(Alignment.TopCenter),
                enter = fadeIn(tween(150)) + slideInVertically { -it / 3 },
                exit = fadeOut(tween(140)) + slideOutVertically { -it / 3 }) {
                Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(
                    Color(0xED0D0E16), Color(0xA30D0E16), Color.Transparent
                ))).safeDrawingPadding().padding(start = 12.dp, top = 8.dp, end = 16.dp, bottom = 30.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconButton(onClick = actions::back, modifier = Modifier.background(Color(0x922C2D3B), CircleShape)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", tint = Color.White)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White,
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(if (continuous) "连续滚动" else "左右翻页", color = Color(0xFFD1CFDD),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (chapters != null) {
                        FilledTonalButton(onClick = { directory = true },
                            contentPadding = PaddingValues(horizontal = 14.dp)) {
                            Icon(Icons.Outlined.List, null, Modifier.size(19.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("目录")
                        }
                    }
                    if (continuous && zoom > 1.01f) {
                        FilledTonalButton(onClick = { actions.resetZoom(); show() },
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xE4333046), contentColor = accent),
                            contentPadding = PaddingValues(horizontal = 14.dp)) {
                            Icon(Icons.Outlined.ZoomOutMap, "还原缩放", Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("${(zoom * 100).roundToInt()}%")
                        }
                    }
                }
            }
            AnimatedVisibility(visible, modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(tween(170)) + slideInVertically { it / 3 },
                exit = fadeOut(tween(140)) + slideOutVertically { it / 3 }) {
                Box(Modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = 14.dp, vertical = 14.dp),
                    contentAlignment = Alignment.BottomCenter) {
                    Surface(Modifier.widthIn(max = 540.dp).fillMaxWidth(), color = Color(0xF51D1D2A), contentColor = Color.White,
                        shape = RoundedCornerShape(26.dp), border = BorderStroke(1.dp, Color(0x25FFFFFF)),
                        shadowElevation = 8.dp) {
                        Column(Modifier.padding(start = 15.dp, end = 15.dp, top = 14.dp, bottom = 13.dp)) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                val current = ((preview ?: index) + 1).coerceIn(1, count)
                                TextButton(onClick = { choosing = true }, enabled = count > 1,
                                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                                    Text("$current / $count", color = Color.White, fontSize = 17.sp,
                                        fontWeight = FontWeight.SemiBold)
                                    if (count > 1) Icon(Icons.Outlined.ArrowDropDown, "选择或输入页码", tint = accent)
                                }
                                Spacer(Modifier.weight(1f))
                                Text(if (preview != null) "松手跳转" else "${(100f * current / count).roundToInt()}%",
                                    color = accent, style = MaterialTheme.typography.labelLarge)
                            }
                            if (count > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { actions.jump(index - 1); show() }, enabled = index > 0) {
                                    Icon(Icons.Outlined.ChevronLeft, "上一页", tint = if (index > 0) Color.White else Color(0x66FFFFFF))
                                }
                                Slider(value = (preview ?: index).toFloat(), valueRange = 0f..(count - 1).toFloat(),
                                    onValueChange = { preview = it.roundToInt() },
                                    onValueChangeFinished = {
                                        preview?.let(actions::jump)
                                        preview = null
                                        show()
                                    }, colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent,
                                        inactiveTrackColor = Color(0xFF464657)),
                                    modifier = Modifier.weight(1f).semantics { contentDescription = "阅读进度" })
                                IconButton(onClick = { actions.jump(index + 1); show() }, enabled = index < count - 1) {
                                    Icon(Icons.Outlined.ChevronRight, "下一页", tint = if (index < count - 1) Color.White else Color(0x66FFFFFF))
                                }
                            } else Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp))
                                .background(Color(0xFF11111B)).padding(4.dp).selectableGroup()) {
                                Mode(false, "翻页", Icons.AutoMirrored.Outlined.MenuBook)
                                Mode(true, "卷轴", Icons.Outlined.ViewDay)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun RowScope.Mode(scroll: Boolean, label: String, icon: ImageVector) {
        val active = continuous == scroll
        val foreground = if (active) ink else Color(0xFFCDCDDF)
        Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
            .background(if (active) accent else Color.Transparent)
            .selectable(active, role = Role.Tab, onClick = {
                if (!active) actions.mode(scroll)
                show()
            }), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(icon, null, Modifier.size(20.dp), tint = foreground)
            Spacer(Modifier.width(8.dp))
            Text(label, fontWeight = FontWeight.SemiBold, color = foreground, fontSize = 15.sp)
        }
    }
}
