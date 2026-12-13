package com.hemanager.mobile.feature.tools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

private fun watchTime(seconds: Double): String {
    val minutes = seconds.toInt() / 60
    return when {
        minutes >= 60 -> (minutes / 60).toString() + " 小时 " + minutes % 60 + " 分"
        minutes > 0 -> minutes.toString() + " 分"
        else -> seconds.roundToInt().toString() + " 秒"
    }
}

internal fun watchSummary(stats: JSONObject): String =
    stats.optInt("view_count").toString() + " 次 · " + stats.optInt("watch_days") + " 天 · " +
        watchTime(stats.optDouble("total_seconds", 0.0))

private fun localTime(raw: String): String {
    val date = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.parse(raw, java.text.ParsePosition(0)) ?: return ""
    return SimpleDateFormat("MM/dd HH:mm", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("Asia/Shanghai")
    }.format(date)
}

@Composable
private fun Caption(value: String) {
    Text(value, style = MaterialTheme.typography.bodySmall, color = ToolPalette.secondaryText)
}

@Composable
private fun HistoryRow(work: JSONObject, caption: String, open: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().clickable { open(work.getInt("id")) }.padding(vertical = 6.dp)) {
        Text(work.text("title"), color = ToolPalette.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Caption(caption)
    }
}

@Composable
private fun Trend(days: List<JSONObject>) {
    val video = ToolPalette.accent
    val manga = ToolPalette.teal
    var selected by remember(days) { mutableIntStateOf(-1) }
    val day = days.getOrNull(selected)
    val v = day?.optDouble("video") ?: days.sumOf { it.optDouble("video") }
    val m = day?.optDouble("manga") ?: days.sumOf { it.optDouble("manga") }
    Text(day?.text("day") ?: "期间合计", color = ToolPalette.text)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("视频 " + watchTime(v), color = video, modifier = Modifier.weight(1f))
        Text("漫画 " + watchTime(m), color = manga, modifier = Modifier.weight(1f))
    }
    if (days.isEmpty()) return
    val max = days.maxOf { it.optDouble("video") + it.optDouble("manga") }
    if (max <= 0) { Caption("这段时间还没有有效观看记录"); return }
    Canvas(Modifier.fillMaxWidth().height(120.dp)
        .semantics { contentDescription = "每日观看时长，点击柱形查看单日统计" }
        .pointerInput(days) {
            detectTapGestures { point ->
                val i = (point.x / size.width * days.size).toInt().coerceIn(days.indices)
                selected = if (selected == i) -1 else i
            }
        }) {
        val step = size.width / days.size
        days.forEachIndexed { i, row ->
            val x = (i + .1f) * step
            val alpha = if (selected < 0 || i == selected) 1f else .45f
            var bottom = size.height
            for ((key, color) in listOf("video" to video, "manga" to manga)) {
                val h = (row.optDouble(key) / max * size.height).toFloat()
                bottom -= h
                drawRect(color, Offset(x, bottom), Size(step * .8f, h), alpha)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Caption(days.first().text("day").takeLast(5))
        Caption("今天")
    }
}

internal fun LazyListScope.preferenceSections(
    data: JSONObject, history: String, select: (String) -> Unit, open: (Int) -> Unit,
    onBrowseRecommendations: () -> Unit,
) {
    val trend = data.optJSONArray("trend").objects()
    val seconds = trend.sumOf { it.optDouble("video") + it.optDouble("manga") }
    val views = data.optInt("views")
    val completed = data.optInt("completions")
    item {
        StatPair("观看时长", watchTime(seconds), Icons.Default.Schedule, ToolPalette.blue,
            "有效观看", views.toString() + " 次", Icons.Default.Visibility, ToolPalette.gold)
    }
    item {
        StatPair("看过的作品", data.optInt("works").toString() + " 部", Icons.Default.Collections, ToolPalette.teal,
            "完成率", if (views > 0) (100.0 * completed / views).roundToInt().toString() + "%" else "—",
            Icons.Default.CheckCircle, ToolPalette.green)
    }
    item {
        NativeSection("观看趋势") {
            Trend(trend)
            Caption("按北京时间统计。看完 " + completed + " 次。有效观看中视频播放跨过 95% 或漫画读到末页计为看完。")
        }
    }
    item {
        NativeSection("最近记录") {
            NativeChoice("记录类型", history, listOf("favorites" to "收藏", "ratings" to "评分", "finished" to "看完"), change = select)
            val events = data.optJSONArray(history).objects()
            if (events.isEmpty()) Caption("这段时间暂无此类记录")
            for (event in events) {
                val value = event.optInt("value")
                val old = event.optInt("previous")
                val action = when (history) {
                    "favorites" -> if (value == 1) "加入收藏" else "取消收藏"
                    "ratings" -> (if (old > 0) old.toString() + " 星 → " else "") +
                        if (value > 0) value.toString() + " 星" else "取消评分"
                    else -> if (event.text("media_type") == "video") "看完视频" else "读完漫画"
                }
                HistoryRow(event, action + " · " + localTime(event.text("changed_at", event.text("completed_at"))), open)
            }
            Caption("仅显示启用后本账号的最近 5 条记录。")
        }
    }
    for ((key, name) in listOf("tags" to "偏好标签", "authors" to "常看作者")) {
        item {
            NativeSection(name) {
                val rows = data.optJSONArray(key).objects()
                if (rows.isEmpty()) Caption("暂无可统计的记录")
                for (row in rows) {
                    Text(row.text("name"), color = ToolPalette.text)
                    Caption(row.optInt("works").toString() + " 部 · " + row.optInt("views") + " 次 · " + watchTime(row.optDouble("seconds")))
                    LinearProgressIndicator(progress = { (row.optDouble("seconds") / rows.first().optDouble("seconds")).toFloat() },
                        modifier = Modifier.fillMaxWidth(), color = ToolPalette.accent, trackColor = ToolPalette.inset)
                }
            }
        }
    }
    for ((key, name) in listOf("repeat" to "反复观看", "worth" to RecommendedCollectionTitle, "idle" to "长期闲置")) {
        item {
            NativeSection(name) {
                Caption(when (key) {
                    "repeat" -> "所选期间至少看过 2 次"
                    "worth" -> RecommendedCollectionCriteria
                    else -> "入库满 90 天，近 90 天无有效观看 · " + data.optInt("idle_count") + " 部 · " + formatBytes(data.optLong("idle_bytes"))
                })
                val rows = data.optJSONArray(key).objects()
                if (rows.isEmpty()) Caption("暂无符合条件的作品")
                for (row in rows) {
                    val note = if (key == "idle") formatBytes(row.optLong("file_size")) + " · " +
                        (localTime(row.text("last_watched_at")).ifEmpty { "暂无有效记录" })
                    else watchSummary(row)
                    HistoryRow(row, note, open)
                }
                if (key == "worth" && rows.isNotEmpty()) {
                    TextButton(onClick = onBrowseRecommendations) { Text("查看全部推荐收藏") }
                }
            }
        }
    }
    item { Caption("观看统计仅包含视频和漫画。启用前的观看无法补录，闲置作品仅供参考。") }
}
