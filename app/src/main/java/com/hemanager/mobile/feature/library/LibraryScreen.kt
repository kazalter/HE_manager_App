package com.hemanager.mobile.feature.library

// =============================================================================
// HE Manager 媒体库主屏 + 全部 V2 子组件 + 私有助手函数
//
// 历史背景：这些代码原先塞在 MainActivity 里造成 6000 行怪兽文件。
// 本次重构整体平移到此文件以脱离 MainActivity 上下文，
// 后续可继续拆到 feature/library/{drawer,filter,card,gallery}/ 子文件。
//
// 入口 fun LibraryScreenV2 是 HeManagerApp 已登录后唯一调用的 composable。
// 依赖：LocalCoverImageLoader / LocalContext / HePrefs / data.image.* / ApiClient
// 所有 fun 标 internal — 同模块可用但模块外不可见。
// =============================================================================

// 根包的活代码（Java POJO/Activity），需在子包显式 import
import com.hemanager.mobile.ApiClient
import com.hemanager.mobile.MediaItem

import android.widget.Toast
import coil.compose.AsyncImage
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.hemanager.mobile.data.HePrefs
import com.hemanager.mobile.data.image.coverDecodeBucketPx
import com.hemanager.mobile.data.image.coverImageRequest
import com.hemanager.mobile.data.media.MediaPagingController
import com.hemanager.mobile.data.media.nextRoamSeed
import com.hemanager.mobile.data.media.MediaQuery
import com.hemanager.mobile.ui.components.LocalCoverImageLoader
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

data class FilterOption(val label: String, val value: String)
enum class LibraryViewMode { Large, Grid, Detail }
internal val imageGalleryMinTileDp = 46f
internal val imageGalleryMaxTileDp = 150f
internal val imageGalleryMinColumns = 3
internal val imageGalleryMaxColumns = 7
internal val imageGalleryPerfLogTag = "ImageGalleryPerf"

/** 图廊性能日志总开关。排查滚动/pinch 卡顿时临时改成 true。 */
internal const val imageGalleryPerfLogEnabled = false
@Composable
internal fun CoilCoverImage(
    url: String?,
    authToken: String = "",
    label: String,
    decodeWidthPx: Int,
    decodeHeightPx: Int,
    crossfadeMillis: Int = 80,
    networkAllowed: Boolean = true,
    networkAllowedProvider: (() -> Boolean)? = null,
    requestRestartKey: Int = 0,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    if (url.isNullOrBlank()) return
    val context = LocalContext.current
    val loader = LocalCoverImageLoader.current
    val width = remember(decodeWidthPx) { coverDecodeBucketPx(decodeWidthPx) }
    val height = remember(decodeHeightPx) { coverDecodeBucketPx(decodeHeightPx) }
    val request = remember(url, authToken, width, height, crossfadeMillis, networkAllowed, requestRestartKey) {
        coverImageRequest(
            context,
            url,
            width,
            height,
            crossfadeMillis,
            networkAllowedProvider?.invoke() ?: networkAllowed,
            authToken,
        )
    }

    AsyncImage(
        model = request,
        contentDescription = label,
        imageLoader = loader,
        contentScale = contentScale,
        modifier = modifier
    )
}

@Composable
internal fun LibraryScreenV2(
    serverUrl: String,
    token: String,
    onOpenCreators: () -> Unit,
    onOpenSettings: () -> Unit,
    onLogout: () -> Unit, favorites: Boolean, pagingController: MediaPagingController,
    onOpenDetail: (Int) -> Unit, onChanged: () -> Unit,
    deletionCoordinator: LibraryDeletionCoordinator,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        LibraryContent(serverUrl, token, onOpenCreators, onOpenSettings, onLogout, maxWidth, favorites, pagingController, onOpenDetail, onChanged, deletionCoordinator)
    }
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun LibraryContent(
    serverUrl: String, token: String, onOpenCreators: () -> Unit, onOpenSettings: () -> Unit,
    onLogout: () -> Unit, contentWidth: androidx.compose.ui.unit.Dp, favorites: Boolean,
    pagingController: MediaPagingController, onOpenDetail: (Int) -> Unit, onChanged: () -> Unit,
    deletionCoordinator: LibraryDeletionCoordinator,
) {
    val context = LocalContext.current
    val coverImageLoader = LocalCoverImageLoader.current
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val galleryPrefs = remember { HePrefs(context) }
    // Read the shared preference on each fresh screen entry, so library/favorites
    // use the latest choice instead of restoring a stale per-tab column count.
    var libraryGridColumns by remember(contentWidth) {
        mutableIntStateOf(if (galleryPrefs.hasLibraryGridColumns) galleryPrefs.libraryGridColumns
            else (contentWidth.value / 190f).toInt().coerceIn(2, 6))
    }
    var mediaType by rememberSaveable { mutableStateOf("") }
    var statusFilter by rememberSaveable { mutableStateOf("") }
    var sourceFilter by rememberSaveable { mutableStateOf("all") }
    var sortFilter by rememberSaveable { mutableStateOf("added") }
    var roamSeed by rememberSaveable { mutableIntStateOf(0) }
    var search by rememberSaveable { mutableStateOf("") }
    var debouncedSearch by rememberSaveable { mutableStateOf(search.trim()) }
    val pagingState by pagingController.state.collectAsState()
    var savedPage by rememberSaveable { mutableIntStateOf(0) }
    val allItems = pagingState.items
    val loading = pagingState.refreshing
    val error = pagingState.error?.let(::readableError)
    val mediaFilters = remember {
        listOf(
            FilterOption("全部", ""),
            FilterOption("视频", "video"),
            FilterOption("漫画", "manga"),
            FilterOption("图片", "image"),
            FilterOption("音频", "audio")
        )
    }
    val statusFilters = remember {
        listOf(
            FilterOption("全部", ""),
            FilterOption("继续看", "viewing"),
            FilterOption("收藏", "favorite"),
            FilterOption("已看完", "viewed")
        )
    }
    var viewMode by rememberSaveable { mutableStateOf(LibraryViewMode.Grid) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    var filterSheetOpen by remember { mutableStateOf(false) }

    var tagSheetItem by remember { mutableStateOf<MediaItem?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    var unauthorizedHandled by remember { mutableStateOf(false) }
    val pendingDeleteIds = deletionCoordinator.pendingIds.keys.toSet()
    val visibleItems = remember(allItems, favorites, statusFilter, sourceFilter, pendingDeleteIds) {
        allItems.filter { item ->
            item.id !in pendingDeleteIds && (!favorites || item.favorite) &&
                matchesStatusV2(item, statusFilter) &&
                matchesSource(item, sourceFilter)
        }
    }
    val maxLibraryColumns = if (contentWidth.value >= 600f) 6 else 4
    val columns = when (viewMode) {
        LibraryViewMode.Large -> 1
        LibraryViewMode.Grid -> libraryGridColumns.coerceIn(1, maxLibraryColumns)
        LibraryViewMode.Detail -> 1
    }
    val mediaRows = remember(visibleItems, columns, mediaType) {
        if (mediaType == "image") emptyList() else visibleItems.chunked(columns)
    }
    val listState = rememberLazyListState()
    var imageGalleryRecyclerView by remember { mutableStateOf<GalleryZoomView?>(null) }
    var imageGalleryLastVisible by remember(imageGalleryRecyclerView) { mutableIntStateOf(RecyclerView.NO_POSITION) }
    var imageGallerySavedPosition by rememberSaveable { mutableIntStateOf(0) }
    var imageGallerySavedOffset by rememberSaveable { mutableIntStateOf(0) }
    var imageGalleryRestorePending by remember { mutableStateOf(true) }
    var imageGalleryBackTopVisible by remember { mutableStateOf(false) }
    val showBackToTopButton by remember {
        derivedStateOf {
            if (mediaType == "image") {
                imageGalleryBackTopVisible
            } else {
                listState.firstVisibleItemIndex > 1 || listState.firstVisibleItemScrollOffset > 360
            }
        }
    }
    DisposableEffect(imageGalleryRecyclerView, pagingController) {
        val recyclerView = imageGalleryRecyclerView
        if (recyclerView == null) return@DisposableEffect onDispose { }
        val listener = object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val layout = recyclerView.layoutManager as? GridLayoutManager ?: return
                imageGalleryLastVisible = layout.findLastVisibleItemPosition()
                val first = layout.findFirstVisibleItemPosition()
                if (imageGalleryRestorePending || first == RecyclerView.NO_POSITION) return
                imageGallerySavedPosition = first
                imageGallerySavedOffset = layout.findViewByPosition(first)?.top ?: 0
            }
        }
        recyclerView.addOnScrollListener(listener)
        listener.onScrolled(recyclerView, 0, 0)
        onDispose { recyclerView.removeOnScrollListener(listener) }
    }

    var imageGalleryStableColumns by remember {
        mutableIntStateOf(galleryPrefs.galleryColumns.coerceIn(imageGalleryMinColumns, imageGalleryMaxColumns))
    }
    var imageGalleryColumnsMigrated by remember { mutableStateOf(galleryPrefs.hasGalleryColumns) }
    var imageGalleryPinching by remember { mutableStateOf(false) }
    val swipeController = remember { SwipeRevealController() }

    val coverWidth = if (viewMode == LibraryViewMode.Detail) 68f else
        ((contentWidth.value - 32f - 12f * (columns - 1)) / columns).coerceAtLeast(1f)
    val coverWidthPx = with(density) { coverWidth.dp.roundToPx() }
    val coverHeightPx = (coverWidthPx * 4f / 3f).roundToInt()
    // The row index already tells us where to prefetch. Avoid scanning the entire
    // library or scheduling a fixed batch of 64 on every scroll stop.
    LaunchedEffect(listState, mediaType, visibleItems, columns, coverWidthPx) {
        if (mediaType == "image" || visibleItems.isEmpty()) return@LaunchedEffect
        var previous = 0
        snapshotFlow {
            val layout = listState.layoutInfo
            val headers = layout.totalItemsCount - mediaRows.size - if (pagingState.appending) 1 else 0
            val first = (listState.firstVisibleItemIndex - headers).coerceAtLeast(0)
            val last = (layout.visibleItemsInfo.lastOrNull()?.index ?: 0) - headers
            first to last
        }.distinctUntilChanged().collectLatest { (first, last) ->
            if (last < first) return@collectLatest
            val forward = first >= previous
            previous = first
            val ahead = (last + 1) * columns
            val behind = first * columns - 1
            val count = maxOf(6, columns * 2)
            val window = if (forward) ahead until ahead + count else behind downTo behind - count + 1
            delay(36)
            warmCovers(context, coverImageLoader, serverUrl, token, visibleItems, window, coverWidthPx, coverHeightPx)
        }
    }

    LaunchedEffect(listState, swipeController) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collectLatest { scrolling ->
                if (scrolling && !swipeController.isDragging) swipeController.close()
            }
    }
    LaunchedEffect(viewMode) { swipeController.close() }

    fun handleUnauthorized(error: Throwable): Boolean {
        if (error !is ApiClient.UnauthorizedException) return false
        if (!unauthorizedHandled) {
            unauthorizedHandled = true
            Toast.makeText(context, readableError(error), Toast.LENGTH_LONG).show()
            onLogout()
        }
        return true
    }

    fun load() = pagingController.refresh()

    // Single dispatch point for all per-card quick actions (long-press grid overlay
    // and left-swipe pane both call this). Optimistic local update first, network
    // call in the background, snackbar feedback on either path.
    fun runQuickAction(item: MediaItem, action: String) {
        swipeController.close()
        when (action) {
            "favorite" -> {
                val target = !item.favorite
                pagingController.updateItem(item.id) { it.copy(favorite = target) }
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching { ApiClient(serverUrl, token).toggleFavorite(item.id, target) }
                    }
                    result.onSuccess { fresh ->
                        pagingController.updateItem(fresh)
                        if (favorites || statusFilter == "favorite") pagingController.refresh()
                        onChanged()
                    }
                    result.onFailure {
                        // Roll back optimistic flip and surface the error.
                        pagingController.updateItem(item.id) { it.copy(favorite = !target) }
                        if (handleUnauthorized(it)) return@onFailure
                        snackbarHostState.showSnackbar(
                            message = "收藏失败: ${readableError(it)}",
                            duration = SnackbarDuration.Short
                        )
                    }
                }
            }
            "tag" -> {
                tagSheetItem = item
            }
            "remove" -> {
                deletionCoordinator.queue(item)
            }
        }
    }

    LaunchedEffect(search) {
        delay(400L)
        debouncedSearch = search.trim()
    }

    fun selectSort(value: String) {
        sortFilter = value
        if (value == "random") {
            roamSeed = nextRoamSeed(roamSeed)
            swipeController.close()
            imageGallerySavedPosition = 0
            imageGallerySavedOffset = 0
            imageGalleryRestorePending = false
            imageGalleryRecyclerView?.scrollToPosition(0)
            listState.requestScrollToItem(0)
        }
    }

    val query = MediaQuery(
        mediaType = mediaType,
        search = debouncedSearch,
        sort = when (sortFilter) {
            "name" -> "title"
            "rating", "opened", "random" -> sortFilter
            else -> "date"
        },
        seed = roamSeed.takeIf { sortFilter == "random" },
        favorites = favorites || statusFilter == "favorite",
        status = statusFilter.takeUnless { it == "favorite" }.orEmpty(),
        source = sourceFilter.takeUnless { it == "all" }.orEmpty(),
    )
    LaunchedEffect(pagingController, query) {
        pagingController.submitQuery(query, initialPage = savedPage)
    }
    // Recheck after each batch and zoom, even if the first batch didn't fill the viewport.
    LaunchedEffect(imageGalleryRecyclerView, query, pagingState, visibleItems.size,
        imageGalleryStableColumns, imageGalleryPinching) {
        val gallery = imageGalleryRecyclerView ?: return@LaunchedEffect
        if (query.mediaType != "image" || pagingState.query != query || imageGalleryPinching ||
            pagingState.refreshing || pagingState.appending || pagingState.error != null) return@LaunchedEffect

        if (imageGalleryRestorePending) {
            if (imageGallerySavedPosition >= visibleItems.size && !pagingState.endReached) {
                pagingController.append()
                return@LaunchedEffect
            }
            if (visibleItems.isNotEmpty() && (imageGallerySavedPosition > 0 || imageGallerySavedOffset != 0)) {
                (gallery.layoutManager as? GridLayoutManager)?.scrollToPositionWithOffset(
                    imageGallerySavedPosition.coerceAtMost(visibleItems.lastIndex), imageGallerySavedOffset)
            }
            imageGalleryRestorePending = false
        }
        if (pagingState.endReached) return@LaunchedEffect
        snapshotFlow { imageGalleryLastVisible }.first { last ->
            visibleItems.isEmpty() || last in 0..visibleItems.lastIndex &&
                visibleItems.lastIndex - last <= imageGalleryStableColumns * 3
        }
        pagingController.append()
    }
    LaunchedEffect(pagingState.pageIndex, pagingState.totalCount, pagingState.refreshing) {
        if (pagingState.refreshing || pagingState.error != null) return@LaunchedEffect
        val total = pagingState.totalCount
        if (total != null && pagingState.pageIndex > 0 && pagingState.pageIndex * pagingController.pageSize >= total) {
            pagingController.goToPage((total - 1).coerceAtLeast(0) / pagingController.pageSize)
        } else if (savedPage != pagingState.pageIndex) {
            savedPage = pagingState.pageIndex
            swipeController.close()
            imageGallerySavedPosition = 0
            imageGallerySavedOffset = 0
            imageGalleryRestorePending = false
            imageGalleryRecyclerView?.scrollToPosition(0)
            listState.scrollToItem(0)
        }
    }
    LaunchedEffect(pagingState.error) {
        pagingState.error?.let { handleUnauthorized(it) }
    }

    // Activity 重回前台时刷新媒体库；首次进入由上方 LaunchedEffect 负责初次加载，跳过避免重复。
    var hasSeenFirstResume by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (hasSeenFirstResume) {
            pagingController.refreshLoadedPages()
        } else {
            hasSeenFirstResume = true
        }
    }

    fun scrollLibraryToTop() {
        swipeController.close()
        scope.launch {
            if (mediaType == "image") {
                imageGalleryRecyclerView?.smoothScrollToPosition(0)
            } else {
                listState.animateScrollToItem(0)
            }
        }
    }

    fun selectLibraryColumns(requested: Int) {
        val selected = requested.coerceIn(1, maxLibraryColumns)
        val first = listState.layoutInfo.visibleItemsInfo.firstOrNull()
        val firstId = (first?.key as? String)?.substringAfter('-')?.toIntOrNull()
        val mediaIndex = visibleItems.indexOfFirst { it.id == firstId }
        val headerCount = if (first != null && mediaIndex >= 0) first.index - mediaIndex / columns else 0
        libraryGridColumns = selected
        galleryPrefs.libraryGridColumns = selected
        viewMode = LibraryViewMode.Grid
        swipeController.close()
        if (first != null && mediaIndex >= 0) scope.launch {
            withFrameNanos { }
            listState.scrollToItem(headerCount + mediaIndex / selected, (-first.offset).coerceAtLeast(0))
        }
    }

    fun commitGalleryColumns(selected: Int) {
        imageGalleryStableColumns = selected
        galleryPrefs.galleryColumns = selected
        imageGalleryColumnsMigrated = true
        imageGalleryPinching = false
    }

    fun selectImageGalleryColumns(requested: Int) {
        if (imageGalleryPinching) return
        val selected = requested.coerceIn(imageGalleryMinColumns, imageGalleryMaxColumns)
        val layout = imageGalleryRecyclerView?.layoutManager as? GridLayoutManager
        val first = layout?.findFirstVisibleItemPosition() ?: RecyclerView.NO_POSITION
        if (first >= 0) layout?.scrollToPositionWithOffset(first, layout.findViewByPosition(first)?.top ?: 0)
        commitGalleryColumns(selected)
    }

    fun openDrawer() {
        swipeController.close()
        scope.launch { drawerState.open() }
    }

    // SaveableStateHolder snapshots this tab when a shortcut switches tabs.
    // Close first so returning from Settings never restores an open drawer.
    fun closeDrawer(afterClose: () -> Unit = {}) {
        scope.launch {
            drawerState.close()
            if (drawerState.isClosed) afterClose()
        }
    }
    androidx.activity.compose.BackHandler(drawerState.isOpen) { closeDrawer() }

    fun openMedia(item: MediaItem) {
        if (swipeController.openKey != null) {
            swipeController.close()
        } else if (!item.missing && item.mediaType in listOf("image", "video")) {
            openItem(context, item, serverUrl, token, playlist = visibleItems, libraryPage = pagingState)
        } else onOpenDetail(item.id)
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        // Closed drawers must never compete with a card or an AndroidView for a drag.
        gesturesEnabled = drawerState.currentValue == DrawerValue.Open,
        drawerContent = {
            LibraryDrawer(
                width = (contentWidth - 52.dp).coerceIn(240.dp, 360.dp),
                serverUrl = serverUrl,
                favorites = favorites,
                totalCount = pagingState.totalCount,
                filters = mediaFilters,
                selectedValue = mediaType,
                selectedStatusValue = statusFilter,
                loading = loading,
                onSelected = { value ->
                    mediaType = value
                    closeDrawer()
                },
                onStatusSelected = { value ->
                    statusFilter = value
                    closeDrawer()
                },
                onRefresh = {
                    closeDrawer()
                    load()
                },
                onSettings = { closeDrawer(onOpenSettings) },
                onOpenCreators = { closeDrawer(onOpenCreators) },
                onLogout = { closeDrawer(onLogout) },
                onClose = { closeDrawer() }
            )
        }
    ) {
        androidx.compose.material3.Scaffold(containerColor = androidx.compose.material3.MaterialTheme.colorScheme.background,
            // The full-screen viewer temporarily hides the bars. Keep the wall's viewport fixed.
            modifier = if (mediaType == "image") Modifier.windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility)
                else Modifier,
            topBar = {
                ShelfHeader(favorites, search, { search = it }, mediaType, mediaFilters, { mediaType = it },
                    viewMode, { viewMode = it }, filterActive = sourceFilter != "all" || statusFilter.isNotBlank() || sortFilter != "added",
                    onFilter = { filterSheetOpen = true }, onRefresh = { load() }, onMenu = ::openDrawer,
                    onReshuffle = if (sortFilter == "random") ({ selectSort("random") }) else null,
                    columns = if (mediaType == "image") imageGalleryStableColumns else columns,
                    columnOptions = if (mediaType == "image") imageGalleryMinColumns..imageGalleryMaxColumns else 1..maxLibraryColumns,
                    galleryMode = mediaType == "image",
                    onColumnsSelected = { if (mediaType == "image") selectImageGalleryColumns(it) else selectLibraryColumns(it) },
                    columnsEnabled = !imageGalleryPinching)
            }) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .pointerInput(drawerState, swipeController) {
                        val edge = 18.dp.toPx()
                        val trigger = 48.dp.toPx()
                        val slop = viewConfiguration.touchSlop
                        val pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = pass)
                            if (down.position.x > edge || drawerState.currentValue != DrawerValue.Closed ||
                                swipeController.openKey != null || swipeController.isDragging || imageGalleryPinching
                            ) return@awaitEachGesture
                            while (true) {
                                val move = awaitPointerEvent(pass).changes.singleOrNull() ?: break
                                if (!move.pressed || move.id != down.id || move.isConsumed || imageGalleryPinching) break
                                val delta = move.position - down.position
                                // Once vertical/diagonal motion wins, never re-arm on this touch.
                                if (delta.x < -slop || abs(delta.y) > slop && abs(delta.y) * 2f > delta.x) break
                                if (delta.x >= trigger && delta.x > abs(delta.y) * 2.5f) {
                                    move.consume()
                                    openDrawer()
                                    break
                                }
                            }
                        }
                    }
            ) {
                if (mediaType == "image") {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val galleryGapDp = 0f
                        val availableWidthDp = maxWidth.value.coerceAtLeast(1f)
                        val galleryColumns = imageGalleryStableColumns
                        val actualImageTileDp = availableWidthDp / galleryColumns
                        DisposableEffect(Unit) {
                            onDispose {
                                imageGalleryRecyclerView = null
                                imageGalleryPinching = false
                            }
                        }
                        // 旧用户迁移：第一次进图廊时如果还没存过 columns 偏好，
                        // 从老的 tileDp + 当前可用宽度反推一个等价列数。
                        LaunchedEffect(availableWidthDp, imageGalleryColumnsMigrated) {
                            if (!imageGalleryColumnsMigrated && availableWidthDp > 1f) {
                                val migrated = imageGalleryColumnsForTile(
                                    galleryPrefs.galleryTileDp
                                        .coerceIn(imageGalleryMinTileDp, imageGalleryMaxTileDp),
                                    availableWidthDp,
                                    galleryGapDp,
                                    imageGalleryStableColumns,
                                    withHysteresis = false
                                ).coerceIn(imageGalleryMinColumns, imageGalleryMaxColumns)
                                imageGalleryStableColumns = migrated
                                galleryPrefs.galleryColumns = migrated
                                imageGalleryColumnsMigrated = true
                            }
                        }

                        Column(modifier = Modifier.fillMaxSize()) {
                            if (error != null) {
                                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                                    ErrorPanelV2(
                                        error = error ?: "",
                                        loading = loading,
                                        onRetry = { pagingController.retry() }
                                    )
                                }
                            }
                            // A resume refresh must not insert a row above already visible tiles.
                            if (loading && visibleItems.isEmpty()) {
                                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                                    LoadingLineV2()
                                }
                            }

                            Box(Modifier.fillMaxSize()) {
                                NativeImageGalleryRecyclerV2(
                                    items = visibleItems,
                                    serverUrl = serverUrl,
                                    token = token,
                                    loading = loading,
                                    error = error,
                                    search = search,
                                    mediaFilters = mediaFilters,
                                    statusFilters = statusFilters,
                                    selectedMediaType = mediaType,
                                    selectedStatus = statusFilter,
                                    viewMode = viewMode,
                                    columns = galleryColumns,
                                    tileDp = actualImageTileDp,
                                    interactionsEnabled = !imageGalleryPinching,
                                    onOpenMedia = ::openMedia,
                                    onSearchChange = { search = it },
                                    onMediaSelected = { mediaType = it },
                                    onStatusSelected = { statusFilter = it },
                                    onOpenFilters = { filterSheetOpen = true },
                                    onViewModeSelected = { viewMode = it },
                                    onMenu = ::openDrawer,
                                    onRefresh = { load() },
                                    onRetry = { pagingController.retry() },
                                    onOpenDetail = onOpenDetail,
                                    onRecycler = { imageGalleryRecyclerView = it },
                                    onBackTopVisible = { visible ->
                                        imageGalleryBackTopVisible = visible
                                    },
                                    inlineHeaders = false,
                                    pinchZoomEnabled = true,
                                    onPinchStart = { point ->
                                        imageGalleryPinching = true
                                        imageGalleryRecyclerView?.begin(point)
                                    },
                                    onPinch = { scale, point -> imageGalleryRecyclerView?.zoom(scale, point) },
                                    onPinchEnd = {
                                        val gallery = imageGalleryRecyclerView
                                        if (gallery != null) gallery.finish(::commitGalleryColumns)
                                        else imageGalleryPinching = false
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                } else {
                val spotlight = if (!favorites && mediaType.isEmpty() && statusFilter.isEmpty() &&
                    search.isBlank() && sourceFilter == "all") {
                    visibleItems.firstOrNull { it.viewStatus == "viewing" } ?: visibleItems.firstOrNull()
                } else null
                val isDragged by listState.interactionSource.collectIsDraggedAsState()
                val focusManager = LocalFocusManager.current
                val keyboardController = LocalSoftwareKeyboardController.current

                LaunchedEffect(isDragged) {
                    if (isDragged) {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (swipeController.openKey != null) {
                                Modifier.pointerInput(swipeController) {
                                    detectTapGestures(onTap = { swipeController.close() })
                                }
                            } else Modifier
                        ),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = if ((pagingState.totalCount ?: 0) > pagingController.pageSize) 56.dp else 28.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (spotlight != null) item(key = "spotlight") {
                        ShelfSpotlight(spotlight, serverUrl, token) { openMedia(spotlight) }
                    }
                    if (error != null) item(key = "error_panel") {
                        ErrorPanelV2(error = error, loading = loading || pagingState.appending,
                            onRetry = { pagingController.retry() })
                    }
                    if (loading) item(key = "loading_line") { LoadingLineV2() }
                    if (!loading && error == null && visibleItems.isEmpty()) {
                        item(key = "library-empty", contentType = "library-empty") {
                            ShelfEmpty(favorites = favorites, filtered = search.isNotEmpty() || mediaType.isNotEmpty() || statusFilter.isNotEmpty() || sourceFilter != "all",
                                onResetFilters = {
                                    mediaType = ""
                                    statusFilter = ""
                                    sourceFilter = "all"
                                    sortFilter = "added"
                                    search = ""
                                }
                            )
                        }
                    }
                    if (visibleItems.isNotEmpty()) item(key = "results-heading") {
                        val title = if (search.isNotBlank()) "搜索结果" else mediaFilters.firstOrNull { it.value == mediaType }?.label ?: "全部"
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Text(if (title == "全部") "全部作品" else title,
                                fontWeight = FontWeight.Bold, style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.weight(1f))
                            val count = pagingState.totalCount
                            if (count != null) androidx.compose.material3.Text("$count 部",
                                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(mediaRows, key = { row -> "${viewMode.name.lowercase()}-${row.first().id}" },
                        contentType = { viewMode }) { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { item ->
                                androidx.compose.runtime.key(item.id) {
                                    Box(Modifier.weight(1f)) {
                                        ShelfTile(item, serverUrl, token, viewMode, swipeController, coverWidthPx, coverHeightPx,
                                            onOpen = { openMedia(item) },
                                            onDetail = { swipeController.close(); onOpenDetail(item.id) },
                                            onAction = { runQuickAction(item, it) })
                                    }
                                }
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    if (pagingState.appending) {
                        item(key = "library-append-loading", contentType = "library-append-loading") {
                            LoadingLineV2()
                        }
                    }
                }
                }

                if (mediaType != "image") {
                    val size = pagingController.pageSize
                    val total = pagingState.totalCount ?: (pagingState.pageIndex * size + allItems.size +
                        if (!pagingState.endReached && allItems.isNotEmpty()) 1 else 0)
                    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)) {
                        com.hemanager.mobile.ui.host.PageNavigator(pagingState.pageIndex, total, size,
                            !loading, pagingController::goToPage)
                    }
                }

                AnimatedVisibility(
                    visible = showBackToTopButton && !imageGalleryPinching,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 18.dp, bottom = 34.dp),
                    enter = fadeIn(tween(120)) + scaleIn(
                        initialScale = 0.88f,
                        animationSpec = tween(150, easing = FastOutSlowInEasing)
                    ),
                    exit = fadeOut(tween(110)) + scaleOut(
                        targetScale = 0.88f,
                        animationSpec = tween(120, easing = FastOutSlowInEasing)
                    )
                ) {
                    BackToTopButtonV2(onClick = ::scrollLibraryToTop)
                }

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = Color(0xEE0F1320),
                        contentColor = Color.White,
                        actionColor = Color(0xFFB8C7FF)
                    )
                }

                if (filterSheetOpen) {
                    FilterBottomSheetV2(
                        mediaFilter = mediaType,
                        onMediaSelected = { mediaType = it },
                        statusFilter = statusFilter,
                        onStatusSelected = { statusFilter = it },
                        sourceFilter = sourceFilter,
                        onSourceSelected = { sourceFilter = it },
                        sortFilter = sortFilter,
                        onSortSelected = ::selectSort,
                        onReset = {
                            mediaType = ""
                            statusFilter = ""
                            sourceFilter = "all"
                            sortFilter = "added"
                        },
                        onDismiss = { filterSheetOpen = false },
                    )
                }

                val sheetItem = tagSheetItem
                if (sheetItem != null) {
                    TagPickerSheetV2(
                        serverUrl = serverUrl,
                        token = token,
                        item = sheetItem,
                        onDismiss = { tagSheetItem = null },
                        onUnauthorized = { error -> handleUnauthorized(error) },
                        onTagAdded = { fresh ->
                            pagingController.updateItem(fresh)
                            tagSheetItem = fresh
                        }
                    )
                }
            }
        }
    }
}
