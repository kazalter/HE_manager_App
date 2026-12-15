package com.hemanager.mobile.data.media

import android.util.Log
import com.hemanager.mobile.ApiClient
import com.hemanager.mobile.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLEncoder
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets

const val DEFAULT_MEDIA_PAGE_SIZE = 48

// Match the Web client's six-digit seed. Only explicit reshuffles start a new order.
internal fun nextRoamSeed(previous: Int): Int {
    var seed: Int
    do {
        seed = kotlin.random.Random.nextInt(100_000, 1_000_000)
    } while (seed == previous)
    return seed
}

data class MediaQuery(
    val mediaType: String = "",
    val search: String = "",
    val sort: String = "date",
    val favorites: Boolean = false,
    val status: String = "",
    val source: String = "",
    val seed: Int? = null,
) : java.io.Serializable {
    fun normalized(): MediaQuery = copy(
        mediaType = mediaType.trim(),
        search = search.trim(),
        sort = sort.trim().ifBlank { "date" },
        seed = seed.takeIf { sort.trim() == "random" },
    )
}

data class MediaPage(
    val items: List<MediaItem>,
    val totalCount: Int?,
    val offset: Int,
)

fun interface MediaPageLoader {
    suspend fun load(query: MediaQuery, limit: Int, offset: Int): MediaPage
}

data class MediaPagingState(
    val pageIndex: Int = 0,
    val query: MediaQuery = MediaQuery(),
    val items: List<MediaItem> = emptyList(),
    val totalCount: Int? = null,
    val refreshing: Boolean = false,
    val appending: Boolean = false,
    val endReached: Boolean = false,
    val error: Throwable? = null,
)

/**
 * Small offset pager used by LibraryScreenV2.
 *
 * Query replacement cancels the active HTTP request. Search debounce is owned by the UI.
 * Refresh and append failures retain the successfully loaded items so retry never blanks the UI.
 */
class MediaPagingController(
    private val scope: CoroutineScope,
    private val loader: MediaPageLoader,
    val pageSize: Int = DEFAULT_MEDIA_PAGE_SIZE,
) {
    private enum class FailedOperation { Refresh, RefreshLoadedPages, Append }

    private val mutableState = MutableStateFlow(MediaPagingState())
    val state: StateFlow<MediaPagingState> = mutableState.asStateFlow()

    private var activeQuery = MediaQuery()
    private var querySubmitted = false
    private var generation = 0L
    private var loadJob: Job? = null
    private var failedOperation: FailedOperation? = null
    private var loadedPageCount = 0
    private var nextOffset = 0
    private var requestedPage = 0

    init {
        require(pageSize in 1..200) { "pageSize must be in 1..200" }
    }

    fun submitQuery(query: MediaQuery, initialPage: Int = 0) {
        val normalized = query.normalized()
        if (querySubmitted && normalized == activeQuery) return

        requestedPage = if (querySubmitted || normalized.mediaType == "image") 0
            else initialPage.coerceIn(0, Int.MAX_VALUE / pageSize)
        querySubmitted = true
        activeQuery = normalized
        generation += 1
        loadJob?.cancel()
        failedOperation = null
        loadedPageCount = 0
        nextOffset = 0
        mutableState.value = MediaPagingState(
            query = normalized,
            refreshing = true,
        )
        loadPage(activeQuery, offset = requestedPage * pageSize, append = false, generationAtStart = generation)
    }

    fun refresh() {
        if (activeQuery.mediaType == "image" && loadedPageCount > 1) refreshLoadedPages()
        else goToPage(mutableState.value.pageIndex)
    }

    fun goToPage(index: Int) {
        if (!querySubmitted || index !in 0..Int.MAX_VALUE / pageSize) return
        requestedPage = index
        generation += 1
        loadJob?.cancel()
        failedOperation = null
        mutableState.value = mutableState.value.copy(
            refreshing = true,
            appending = false,
            error = null,
        )
        loadPage(activeQuery, offset = index * pageSize, append = false, generationAtStart = generation)
    }

    /** Refresh the already browsed pages without publishing a truncated first page. */
    fun refreshLoadedPages() {
        if (!querySubmitted) return
        if (mutableState.value.pageIndex != 0) return goToPage(mutableState.value.pageIndex)
        val targetPages = loadedPageCount.coerceAtLeast(1)
        val query = activeQuery
        generation += 1
        val generationAtStart = generation
        loadJob?.cancel()
        failedOperation = null
        mutableState.value = mutableState.value.copy(refreshing = true, appending = false, error = null)
        loadJob = scope.launch {
            try {
                val refreshed = linkedMapOf<Int, MediaItem>()
                var offset = 0
                var total: Int? = null
                var pages = 0
                var endReached = false
                while (pages < targetPages && !endReached) {
                    val page = loader.load(query, pageSize, offset)
                    currentCoroutineContext().ensureActive()
                    if (generationAtStart != generation) return@launch
                    page.items.forEach { if (it.id !in refreshed) refreshed[it.id] = it }
                    // Advance by the raw response length, even when IDs overlap. The
                    // bounded page count also prevents a bad endpoint looping forever.
                    offset += page.items.size
                    pages += 1
                    total = page.totalCount ?: total
                    endReached = page.items.size < pageSize || total?.let { offset >= it } == true
                }
                loadedPageCount = pages
                nextOffset = offset
                mutableState.value = mutableState.value.copy(
                    query = query,
                    items = refreshed.values.toList(),
                    totalCount = total,
                    refreshing = false,
                    appending = false,
                    endReached = endReached,
                    error = null,
                )
                failedOperation = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (throwable: Throwable) {
                if (generationAtStart != generation) return@launch
                failedOperation = FailedOperation.RefreshLoadedPages
                mutableState.value = mutableState.value.copy(refreshing = false, appending = false, error = throwable)
            }
        }
    }

    fun append() {
        val snapshot = mutableState.value
        if (!querySubmitted || snapshot.refreshing || snapshot.appending || snapshot.endReached) return

        failedOperation = null
        mutableState.value = snapshot.copy(appending = true, error = null)
        loadPage(
            query = activeQuery,
            offset = nextOffset,
            append = true,
            generationAtStart = generation,
        )
    }

    fun retry() {
        when (failedOperation) {
            FailedOperation.Append -> append()
            FailedOperation.RefreshLoadedPages -> refreshLoadedPages()
            FailedOperation.Refresh -> goToPage(requestedPage)
            null -> refresh()
        }
    }

    fun updateItem(item: MediaItem) {
        mutableState.value = mutableState.value.copy(
            items = mutableState.value.items.map { current ->
                if (current.id == item.id) item else current
            }
        )
    }

    fun updateItem(id: Int, transform: (MediaItem) -> MediaItem) {
        mutableState.value = mutableState.value.copy(
            items = mutableState.value.items.map { current ->
                if (current.id == id) transform(current) else current
            }
        )
    }

    fun removeItem(id: Int) {
        val snapshot = mutableState.value
        nextOffset = (nextOffset - snapshot.items.count { it.id == id }).coerceAtLeast(0)
        mutableState.value = snapshot.copy(
            items = snapshot.items.filterNot { it.id == id },
            totalCount = snapshot.totalCount?.let { (it - 1).coerceAtLeast(0) },
        )
    }

    fun close() {
        generation += 1
        loadJob?.cancel()
    }

    private fun loadPage(
        query: MediaQuery,
        offset: Int,
        append: Boolean,
        generationAtStart: Long,
    ) {
        loadJob = scope.launch {
            try {
                val page = loader.load(query, pageSize, offset)
                currentCoroutineContext().ensureActive()
                if (generationAtStart != generation) return@launch

                // Deletion or a new filter can make a previously valid last page disappear.
                if (!append && offset > 0 && page.items.isEmpty()) {
                    val last = ((page.totalCount ?: offset) - 1).coerceAtLeast(0) / pageSize
                    if (last < offset / pageSize) {
                        goToPage(last)
                        return@launch
                    }
                }
                val previous = if (append) mutableState.value.items else emptyList()
                val merged = (previous + page.items).distinctBy(MediaItem::id)
                nextOffset = offset + page.items.size
                loadedPageCount = if (append) loadedPageCount + 1 else 1
                mutableState.value = mutableState.value.copy(
                    query = query,
                    pageIndex = if (append) mutableState.value.pageIndex else offset / pageSize,
                    items = merged,
                    totalCount = page.totalCount,
                    refreshing = false,
                    appending = false,
                    endReached = page.totalCount?.let { nextOffset >= it } == true ||
                        page.items.size < pageSize,
                    error = null,
                )
                failedOperation = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (throwable: Throwable) {
                if (generationAtStart != generation) return@launch
                failedOperation = if (append) FailedOperation.Append else FailedOperation.Refresh
                mutableState.value = mutableState.value.copy(
                    refreshing = false,
                    appending = false,
                    error = throwable,
                )
            }
        }
    }
}

/** Cancellable, header-authenticated implementation of GET /mobile/media. */
class ServerMediaPageLoader(
    serverUrl: String,
    private val token: String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : MediaPageLoader {
    private val baseUrl = ApiClient.trimSlash(serverUrl)

    override suspend fun load(query: MediaQuery, limit: Int, offset: Int): MediaPage {
        require(limit in 1..200) { "limit must be in 1..200" }
        require(offset >= 0) { "offset must be non-negative" }

        var lastError: Exception? = null
        val delaysMs = longArrayOf(200L, 600L)
        for (attempt in 0..delaysMs.size) {
            try {
                return requestPage(query.normalized(), limit, offset)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (!isRetryableNetworkError(error) || attempt == delaysMs.size) throw error
                lastError = error
                delay(delaysMs[attempt])
            }
        }
        throw lastError ?: IllegalStateException("请求失败")
    }

    private suspend fun requestPage(query: MediaQuery, limit: Int, offset: Int): MediaPage =
        withContext(ioDispatcher) {
            val path = buildMediaPath(query, limit, offset)
            Log.d(LOG_TAG, "GET $path Authorization=Bearer <redacted>")
            val connection = URI(baseUrl + path).toURL().openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 8_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("Accept", "application/json")
            if (token.isNotBlank()) {
                connection.setRequestProperty("Authorization", "Bearer $token")
            }
            val cancellationHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
                if (cause is CancellationException) connection.disconnect()
            }
            try {
                val code = connection.responseCode
                val body = readResponseBody(
                    if (code in 200..299) connection.inputStream else connection.errorStream
                )
                currentCoroutineContext().ensureActive()
                if (code !in 200..299) throwHttpError(code, body)

                val array = JSONArray(body)
                val items = buildList {
                    for (index in 0 until array.length()) {
                        add(MediaItem.fromJson(array.getJSONObject(index)))
                    }
                }
                val totalCount = parseTotalCount(
                    connection.getHeaderField(TOTAL_COUNT_HEADER),
                )
                Log.d(
                    LOG_TAG,
                    "page ok offset=$offset limit=$limit count=${items.size} total=$totalCount"
                )
                MediaPage(items = items, totalCount = totalCount, offset = offset)
            } finally {
                cancellationHandle.dispose()
                connection.disconnect()
            }
        }

    companion object {
        private const val LOG_TAG = "MediaPaging"
        private const val TOTAL_COUNT_HEADER = "X-Total-Count"

        internal fun buildMediaPath(query: MediaQuery, limit: Int, offset: Int): String {
            val parameters = buildList {
                add("limit=${encode(limit.toString())}")
                add("offset=${encode(offset.toString())}")
                if (query.mediaType.isNotBlank()) add("media_type=${encode(query.mediaType)}")
                if (query.search.isNotBlank()) add("search=${encode(query.search)}")
                if (query.favorites) add("favorite=true")
                if (query.status.isNotBlank()) add("view_status=${encode(query.status)}")
                if (query.source.isNotBlank()) add("source_site=${encode(query.source)}")
                if (query.favorites || query.status.isNotBlank() || query.source.isNotBlank()) add("is_missing=false")
                add("sort=${encode(query.sort.ifBlank { "date" })}")
                if (query.sort == "random") query.seed?.let { add("seed=$it") }
            }
            val endpoint = if (query.favorites || query.status.isNotBlank() || query.source.isNotBlank()) "/media" else "/mobile/media"
            return "$endpoint?${parameters.joinToString("&")}"
        }

        internal fun parseTotalCount(header: String?): Int? {
            return header?.trim()?.toIntOrNull()?.coerceAtLeast(0)
        }

        private fun encode(value: String): String =
            URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

        private fun readResponseBody(stream: InputStream?): String {
            if (stream == null) return ""
            BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { reader ->
                return buildString {
                    var line = reader.readLine()
                    while (line != null) {
                        append(line)
                        line = reader.readLine()
                    }
                }
            }
        }

        private fun throwHttpError(code: Int, body: String): Nothing {
            val message = runCatching {
                JSONObject(body).optString("detail", body)
            }.getOrDefault(body).ifBlank { "HTTP $code" }
            if (code == HttpURLConnection.HTTP_UNAUTHORIZED) {
                throw ApiClient.UnauthorizedException(message.ifBlank { "登录已过期，请重新登录" })
            }
            throw RuntimeException(message)
        }

        private fun isRetryableNetworkError(error: Exception): Boolean =
            error is SocketTimeoutException || error is ConnectException || error is UnknownHostException
    }
}
