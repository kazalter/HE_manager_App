package com.hemanager.mobile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class Story(
    val book: Int, val volume: String, val name: String, val start: Int, val end: Int,
    val series: String, val order: Int, val date: String,
)

class ReaderChapterSource(private val api: ApiClient, val id: Int, private val title: String) {
    private fun read(book: Int): JSONObject {
        val data = api.getJsonObject("/mobile/manga/$book/chapters")
        check(data.optString("source") != "stale") { "stale" }
        return data
    }

    private fun entries(data: JSONObject, book: Int, volume: String): List<Story> {
        val rows = data.getJSONArray("chapters")
        return List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            Story(book, volume, row.getString("title"), row.getInt("start"), row.getInt("end"),
                row.optString("series"), row.optInt("order"), row.optString("date"))
        }
    }

    internal suspend fun load() = withContext(Dispatchers.IO) {
        val data = read(id)
        val books = data.getJSONArray("books")
        buildList {
            addAll(entries(data, id, title))
            for (i in 0 until books.length()) {
                val book = books.getJSONObject(i)
                addAll(entries(book, book.getInt("id"), book.getString("title")))
            }
        }
    }

    internal suspend fun valid(story: Story) = withContext(Dispatchers.IO) {
        story in entries(read(story.book), story.book, story.volume)
    }
}

@Composable
internal fun ChapterDialog(source: ReaderChapterSource, page: Int, dismiss: () -> Unit, select: (Story) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    var stories by remember { mutableStateOf<List<Story>?>(null) }
    var error by remember { mutableStateOf("") }
    var jumping by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(source, attempt) {
        error = ""
        stories = null
        try {
            stories = source.load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = if (e.message == "stale") "页面有变动，请先在电脑端校正目录" else "无法加载目录"
        }
    }
    fun jump(row: Story) {
        if (jumping) return
        if (row.book == source.id) return select(row)
        jumping = true
        scope.launch {
            try {
                if (source.valid(row)) select(row) else error = "分册目录已变更，请刷新"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "暂时无法打开该篇，请刷新目录"
            } finally {
                jumping = false
            }
        }
    }
    val current = stories?.firstOrNull { it.book == source.id && page in it.start..it.end }
    val sequel = current?.takeIf { it.series.isNotEmpty() }?.let { here ->
        stories?.firstOrNull { it.series == here.series && it.order == here.order + 1 }
    }
    val rows = remember(stories, tab, query) {
        val needle = query.trim()
        val filtered = stories.orEmpty().filter { row ->
            (tab != 0 || row.book == source.id) && (tab != 2 || row.series.isNotBlank()) &&
                listOf(row.name, row.series, row.date, row.volume).any { it.contains(needle, ignoreCase = true) }
        }
        if (tab == 2) filtered.sortedWith(compareBy({ it.series }, { it.order })) else filtered
    }
    val state = rememberLazyListState()
    LaunchedEffect(stories, tab, query) {
        if (rows.isNotEmpty()) state.scrollToItem(if (query.isBlank()) rows.indexOf(current).coerceAtLeast(0) else 0)
    }

    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.safeDrawingPadding().padding(8.dp).widthIn(max = 540.dp)
            .fillMaxWidth().fillMaxHeight(0.93f), shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("目录 · 第 ${page} 页", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (sequel != null) TextButton(onClick = { jump(sequel) }, enabled = !jumping) { Text("读续篇") }
                    TextButton(onClick = dismiss) { Text("关闭") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("本册", "同作者", "系列连读").forEachIndexed { i, label ->
                        FilterChip(selected = tab == i, onClick = { tab = i }, label = { Text(label) })
                    }
                }
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("搜索篇名、系列、分册或日期") }, shape = RoundedCornerShape(14.dp))
                if (jumping || stories == null && error.isBlank()) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error.isNotBlank()) TextButton(onClick = { attempt++ }) { Text("$error · 重试") }
                else if (stories != null && rows.isEmpty()) Text(
                    if (query.isNotBlank()) "没有匹配的篇目" else "暂无篇目，可在电脑端编辑并保存目录",
                    Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodyMedium)
                LazyColumn(state = state, modifier = Modifier.weight(1f)) {
                    itemsIndexed(rows, key = { _, row -> "${row.book}:${row.start}" }) { i, row ->
                        val previous = rows.getOrNull(i - 1)
                        val heading = when {
                            tab == 2 && row.series != previous?.series -> row.series
                            tab == 1 && row.book != previous?.book -> row.volume
                            else -> null
                        }
                        if (heading != null) Text(heading, Modifier.padding(top = 16.dp, bottom = 4.dp),
                            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        val active = current == row
                        val info = listOfNotNull(
                            if (active) "在读" else null, "第 ${row.start}–${row.end} 页",
                            if (row.series.isNotEmpty()) "${row.series} · ${row.order}" else null,
                            row.date.takeIf { it.isNotBlank() }, if (tab == 2) row.volume else null
                        ).joinToString("  ·  ")
                        ListItem(headlineContent = { Text(row.name) },
                            supportingContent = { Text(info, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            colors = ListItemDefaults.colors(containerColor = if (active)
                                MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface),
                            modifier = Modifier.clickable(enabled = !jumping) { jump(row) })
                    }
                }
            }
        }
    }
}
