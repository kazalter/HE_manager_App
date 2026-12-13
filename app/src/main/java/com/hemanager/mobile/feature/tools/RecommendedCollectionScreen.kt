package com.hemanager.mobile.feature.tools

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import org.json.JSONArray
import org.json.JSONObject

internal const val RecommendedCollectionTitle = "推荐收藏"
internal const val RecommendedCollectionCriteria = "累计有效观看至少 3 次、跨 2 天，且尚未收藏"
private const val pageSize = 30

@Composable
internal fun RecommendedCollectionScreen(
    server: String,
    token: String,
    onBack: () -> Unit,
    onLogout: () -> Unit,
) {
    val state = rememberNativeActions(server, token, onLogout)
    val listState = rememberLazyListState()
    var works by remember(state) { mutableStateOf<List<JSONObject>?>(null) }
    var nextOffset by remember(state) { mutableIntStateOf(0) }
    var hasMore by remember(state) { mutableStateOf(false) }
    var detail by rememberSaveable(server, token) { mutableIntStateOf(0) }

    fun load(reset: Boolean) {
        state.run {
            val offset = if (reset) 0 else nextOffset
            val response = state.api.request(query("/media", "worth" to true, "sort" to "watch_days",
                "limit" to pageSize, "offset" to offset))
            val page = (response.value as JSONArray).objects()
            // Older servers can ignore the filter and return the ordinary library.
            check(page.all { item ->
                val views = item.optJSONObject("viewing")
                views != null && views.optInt("view_count") >= 3 && views.optInt("watch_days") >= 2 &&
                    !item.optBoolean("favorite") && !item.optBoolean("is_missing")
            }) { "当前服务器没有返回有效的推荐收藏数据" }

            val previous = if (reset) emptyList() else works.orEmpty()
            works = (previous + page).distinctBy { it.getInt("id") }
            nextOffset = offset + page.size
            hasMore = page.isNotEmpty() && (response.total?.let { nextOffset < it } ?: (page.size == pageSize))
        }
    }

    LaunchedEffect(state) { if (detail == 0) load(reset = true) }
    if (detail > 0) {
        NativeMediaDetail(server, token, detail, {
            detail = 0
            load(reset = true)
        }, onLogout)
        return
    }

    NativeScene(RecommendedCollectionTitle, state, onBack, { load(reset = true) }, listState = listState) {
        item {
            Text(RecommendedCollectionCriteria, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (works?.isEmpty() == true) item {
            Text("暂无符合条件的作品", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(works.orEmpty(), key = { it.getInt("id") }) { item ->
            NativeMediaRow(item, state.api, subtitle = item.optJSONObject("viewing")?.let(::watchSummary)) {
                // Let an in-flight pagination request finish before opening another page.
                if (!state.busy) detail = item.getInt("id")
            }
        }
        if (hasMore) item {
            OutlinedButton(onClick = { load(reset = false) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                Text("加载更多")
            }
        }
    }
}
