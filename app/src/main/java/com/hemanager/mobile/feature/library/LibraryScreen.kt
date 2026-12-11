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
import coil.load
import coil.request.Disposable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.hemanager.mobile.data.HePrefs
import com.hemanager.mobile.data.image.coverDecodeBucketPx
import com.hemanager.mobile.data.image.coverImageRequest
import com.hemanager.mobile.data.image.imageGalleryDecodeBucketPx
import com.hemanager.mobile.data.image.isCoverInMemory
import com.hemanager.mobile.data.media.MediaPagingController
import com.hemanager.mobile.data.media.MediaQuery
import com.hemanager.mobile.data.media.ServerMediaPageLoader
import com.hemanager.mobile.feature.login.LoginScreen
import com.hemanager.mobile.ui.components.BrandMark
import com.hemanager.mobile.ui.components.GlassPanel
import com.hemanager.mobile.ui.components.LocalCoverImageLoader
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.roundToInt

data class FilterOption(val label: String, val value: String)
data class GalleryPinchAnchor(val itemIndex: Int, val topOffsetPx: Int)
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
private fun LibraryContent(
    serverUrl: String, token: String, onOpenCreators: () -> Unit, onOpenSettings: () -> Unit,
    onLogout: () -> Unit, contentWidth: androidx.compose.ui.unit.Dp, favorites: Boolean,
    pagingController: MediaPagingController, onOpenDetail: (Int) -> Unit, onChanged: () -> Unit,
    deletionCoordinator: LibraryDeletionCoordinator,
) {
    val context = LocalContext.current
    val coverImageLoader = LocalCoverImageLoader.current
    val hostUiController = com.hemanager.mobile.ui.host.LocalHostUiController.current
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val galleryPrefs = remember { HePrefs(context) }
    // Read the shared preference on each fresh screen entry, so library/favorites
    // use the latest choice instead of restoring a stale per-tab column count.
    var libraryGridColumns by remember { mutableIntStateOf(galleryPrefs.libraryGridColumns) }
    var mediaType by rememberSaveable { mutableStateOf("") }
    var statusFilter by rememberSaveable { mutableStateOf("") }
    var sourceFilter by rememberSaveable { mutableStateOf("all") }
    var sortFilter by rememberSaveable { mutableStateOf("added") }
    var search by rememberSaveable { mutableStateOf("") }
    var debouncedSearch by rememberSaveable { mutableStateOf(search.trim()) }
    val pagingState by pagingController.state.collectAsState()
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

    // --- Drawer snap safety-net ---
    // Activity dispatchTouchEvent edge gesture and the Compose ModalNavigationDrawer
    // AnchoredDraggable both track the same touch events. In some release-timing
    // scenarios the AnchoredDraggable settle never fires, leaving the drawer visually
    // stuck at a mid-position. This monitors the offset: if animation has stopped
    // and the offset is not at the settled Closed or Open positions, force-snap it.
    LaunchedEffect(drawerState) {
        snapshotFlow {
            Triple(
                drawerState.currentOffset,
                drawerState.isAnimationRunning,
                drawerState.currentValue
            )
        }.collectLatest { (offset, animating, currentValue) ->
            if (animating || offset.isNaN()) return@collectLatest
            
            val drawerWidthPx = with(density) { 320.dp.toPx() }
            val expectedOffset = if (currentValue == DrawerValue.Closed) -drawerWidthPx else 0f
            val isStuck = kotlin.math.abs(offset - expectedOffset) > 1f
            
            if (isStuck) {
                delay(300)
                // Re-check after delay to ensure it's still stuck and not animating
                val postOffset = drawerState.currentOffset
                val postAnimating = drawerState.isAnimationRunning
                val postValue = drawerState.currentValue
                if (!postAnimating && !postOffset.isNaN()) {
                    val postExpectedOffset = if (postValue == DrawerValue.Closed) -drawerWidthPx else 0f
                    if (kotlin.math.abs(postOffset - postExpectedOffset) > 1f) {
                        scope.launch {
                            // Snap to whichever side it is closer to
                            if (postOffset > -drawerWidthPx / 2f) {
                                drawerState.open()
                            } else {
                                drawerState.close()
                            }
                        }
                    }
                }
            }
        }
    }

    // Edge drawer gesture bridge: for Compose lists the ModalNavigationDrawer handles
    // its own gestures; for the image gallery (AndroidView/RecyclerView) the Activity-
    // level dispatchTouchEvent edge gesture fires drawerState.open() as a fallback.
    DisposableEffect(hostUiController, drawerState, scope) {
        hostUiController.setEdgeDrawerOpenRequester {
            scope.launch { drawerState.open() }
        }
        hostUiController.setEdgeDrawerGestureEnabled(true)
        onDispose {
            hostUiController.setEdgeDrawerGestureEnabled(false)
            hostUiController.setEdgeDrawerOpenRequester(null)
        }
    }
    LaunchedEffect(hostUiController, mediaType) {
        hostUiController.setEdgeDrawerGestureEnabled(mediaType == "image")
    }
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
    val mediaRows = remember(visibleItems, columns) { visibleItems.chunked(columns) }
    val listState = rememberLazyListState()
    val imageGridState = rememberLazyGridState()
    var coverPrefetchJob by remember { mutableStateOf<Job?>(null) }
    val coverPrefetchDisposables = remember { mutableListOf<coil.request.Disposable>() }
    var visibleCoverWarmupJob by remember { mutableStateOf<Job?>(null) }
    val visibleCoverWarmupDisposables = remember { mutableListOf<coil.request.Disposable>() }
    var imageGalleryRecyclerView by remember { mutableStateOf<RecyclerView?>(null) }
    var imageGallerySavedPosition by rememberSaveable { mutableIntStateOf(0) }
    var imageGallerySavedOffset by rememberSaveable { mutableIntStateOf(0) }
    var imageGalleryRestorePending by remember { mutableStateOf(true) }
    var imageGalleryBackTopVisible by remember { mutableStateOf(false) }
    var imageGalleryCurrentColumns by remember { mutableStateOf(5) }
    val imageGalleryNetworkAllowed = remember { AtomicBoolean(true) }
    val imageGalleryNetworkAllowedProvider = remember(imageGalleryNetworkAllowed) {
        { imageGalleryNetworkAllowed.get() }
    }
    val imageGalleryLastPrefetchStart = remember { AtomicInteger(0) }
    var imageGalleryLoadGeneration by remember { mutableIntStateOf(0) }
    val showBackToTopButton by remember {
        derivedStateOf {
            if (mediaType == "image") {
                imageGalleryBackTopVisible
            } else {
                listState.firstVisibleItemIndex > 1 || listState.firstVisibleItemScrollOffset > 360
            }
        }
    }
    LaunchedEffect(listState, viewMode, mediaType, pagingController, mediaRows.size) {
        if (mediaType == "image") return@LaunchedEffect
        val expectedMediaRows = mediaRows.size
        snapshotFlow {
            val layout = listState.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            last to layout.totalItemsCount
        }
            .distinctUntilChanged()
            .collect { (last, total) ->
                val prefetchRows = if (viewMode == LibraryViewMode.Grid) 4 else 10
                // LazyColumn briefly reports the old header-only layout on refresh. Waiting
                // until the loaded media rows are present prevents an eager second-page fetch.
                if (
                    expectedMediaRows > 0 &&
                    total >= expectedMediaRows &&
                    last >= total - prefetchRows - 1
                ) {
                    pagingController.append()
                }
            }
    }

    DisposableEffect(imageGalleryRecyclerView, pagingController) {
        val recyclerView = imageGalleryRecyclerView
        if (recyclerView == null) return@DisposableEffect onDispose { }
        val listener = object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val layout = recyclerView.layoutManager as? GridLayoutManager ?: return
                val first = layout.findFirstVisibleItemPosition().coerceAtLeast(0)
                imageGallerySavedPosition = first
                imageGallerySavedOffset = layout.findViewByPosition(first)?.top ?: 0
                val last = layout.findLastVisibleItemPosition()
                val total = recyclerView.adapter?.itemCount ?: 0
                if (total > 0 && last >= total - 11) pagingController.append()
            }
        }
        recyclerView.addOnScrollListener(listener)
        onDispose { recyclerView.removeOnScrollListener(listener) }
    }

    LaunchedEffect(imageGalleryRecyclerView, allItems.size, imageGalleryRestorePending) {
        val recyclerView = imageGalleryRecyclerView ?: return@LaunchedEffect
        if (!imageGalleryRestorePending) return@LaunchedEffect
        if (imageGallerySavedPosition == 0) {
            imageGalleryRestorePending = false
            return@LaunchedEffect
        }
        if (allItems.size > imageGallerySavedPosition) {
            (recyclerView.layoutManager as? GridLayoutManager)?.scrollToPositionWithOffset(
                imageGallerySavedPosition,
                imageGallerySavedOffset,
            )
            imageGalleryRestorePending = false
        }
    }
    // 列数是 pinch 的主单位（用户偏好稳定值就是列数，不是瓦片像素）。pinch 期间
    // 只动 pinchVisualScale，不动 spanCount；松手时一次性 swap 列数 + snap scale 回 1。
    val initialImageGalleryColumns = remember {
        galleryPrefs.galleryColumns.coerceIn(imageGalleryMinColumns, imageGalleryMaxColumns)
    }
    var imageGalleryStableColumns by remember { mutableIntStateOf(initialImageGalleryColumns) }
    var imageGalleryPinchStartColumns by remember { mutableIntStateOf(initialImageGalleryColumns) }
    var imageGalleryColumnsMigrated by remember {
        mutableStateOf(galleryPrefs.hasGalleryColumns)
    }
    var imageGalleryPinching by remember { mutableStateOf(false) }
    // pinch 松手后 visual-scale animateTo→snap 阶段为 true，期间禁止 prefetch/warmup
    // 这样新瓦片 decode 不会跟旧帧打架。settle 完成后回 false。
    var imageGallerySettling by remember { mutableStateOf(false) }
    var imageGalleryInteractionsEnabled by remember { mutableStateOf(true) }
    var imageGalleryAnchor by remember { mutableStateOf<GalleryPinchAnchor?>(null) }
    var imageGalleryAnchorJob by remember { mutableStateOf<Job?>(null) }
    // 当前实际渲染的瓦片 dp（由列数 + 容器宽度推算）。由 gallery 渲染块在 BoxWithConstraints
    // 内 LaunchedEffect 更新；下游 prefetch/warmup/decode-size 逻辑读它来选合适的图大小。
    var renderedImageTileDp by remember { mutableFloatStateOf(78f) }
    // Visual-scale pinch 模型：pinch 期间只通过 graphicsLayer 把 RecyclerView 容器
    // scaleX/Y，spanCount 不变；松手 animateTo(handoffScale)，handoff 时刻 (oldTile×scale)
    // == newTile×1，所以同帧 swap 列数 + snap scale=1 视觉上无缝。
    val pinchVisualScale = remember { Animatable(1f) }
    var pinchFocalPx by remember { mutableStateOf(Offset(0f, 0f)) }
    var pinchRecyclerSizePx by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val swipeController = remember { SwipeRevealController() }

    fun imageGalleryTileForColumns(availableWidthDp: Float, gapDp: Float, columns: Int): Float {
        return ((availableWidthDp - gapDp * (columns - 1)) / columns).coerceAtLeast(1f)
    }

    fun nearestImageGalleryPreset(sizeDp: Float, availableWidthDp: Float, gapDp: Float): Float {
        return (imageGalleryMinColumns..imageGalleryMaxColumns)
            .map { columns -> imageGalleryTileForColumns(availableWidthDp, gapDp, columns) }
            .minByOrNull { abs(it - sizeDp) }
            ?: imageGalleryTileForColumns(availableWidthDp, gapDp, 5)
    }

    fun captureImageGalleryAnchor(focalPoint: Offset): GalleryPinchAnchor? {
        // 用真实的图廊 RecyclerView 而不是 LazyGridState（后者在当前架构下不挂在
        // 图廊路径上，只是历史遗留 state）。挑离 focal 最近的可见瓦片作锚点。
        val recyclerView = imageGalleryRecyclerView ?: return null
        val nativeHeaderCount = 4  // Gallery adapter 默认 inlineHeaders=true 时 4 个 header
        val closest = (0 until recyclerView.childCount)
            .mapNotNull { idx ->
                val child = recyclerView.getChildAt(idx) ?: return@mapNotNull null
                val adapterPosition = recyclerView.getChildAdapterPosition(child)
                // inlineHeaders=false 时实际 header 0 个，>= 0 的位置都是瓦片；
                // inlineHeaders=true 时跳过前 nativeHeaderCount。这里用宽松条件 >= 0。
                if (adapterPosition < 0) return@mapNotNull null
                val centerX = child.left + child.width / 2f
                val centerY = child.top + child.height / 2f
                Triple(child, adapterPosition, abs(centerX - focalPoint.x) + abs(centerY - focalPoint.y))
            }
            .minByOrNull { it.third }
            ?: return null
        return GalleryPinchAnchor(
            itemIndex = closest.second,
            topOffsetPx = closest.first.top
        )
    }

    fun scheduleImageGalleryAnchorCorrection() {
        val anchor = imageGalleryAnchor ?: return
        val recyclerView = imageGalleryRecyclerView ?: return
        imageGalleryAnchorJob?.cancel()
        imageGalleryAnchorJob = scope.launch {
            withFrameNanos { }
            (recyclerView.layoutManager as? GridLayoutManager)
                ?.scrollToPositionWithOffset(anchor.itemIndex, anchor.topOffsetPx)
        }
    }

    fun coverPrefetchStartIndex(): Int {
        val visibleIds = if (mediaType == "image") {
            imageGridState.layoutInfo.visibleItemsInfo.mapNotNull {
                (it.key as? String)?.removePrefix("image-gallery-")?.toIntOrNull()
            }
        } else {
            listState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                val key = info.key as? String
                when {
                    key?.startsWith("large-") == true -> key.removePrefix("large-").toIntOrNull()
                    key?.startsWith("detail-") == true -> key.removePrefix("detail-").toIntOrNull()
                    key?.startsWith("grid-") == true -> key.removePrefix("grid-").toIntOrNull()
                    else -> null
                }
            }
        }
        val firstVisibleId = visibleIds.firstOrNull() ?: return 0
        return visibleItems.indexOfFirst { it.id == firstVisibleId }.coerceAtLeast(0)
    }

    fun imageGalleryVisibleMediaIndices(): List<Int> {
        if (mediaType != "image") return emptyList()
        return imageGridState.layoutInfo.visibleItemsInfo.mapNotNull {
            val id = (it.key as? String)
                ?.removePrefix("image-gallery-")
                ?.toIntOrNull()
                ?: return@mapNotNull null
            visibleItems.indexOfFirst { media -> media.id == id }.takeIf { index -> index >= 0 }
        }
    }

    fun imageGalleryWarmupMediaIndices(): List<Int> {
        val visibleIndices = imageGalleryVisibleMediaIndices()
        if (visibleIndices.isNotEmpty()) return visibleIndices
        val startIndex = coverPrefetchStartIndex()
        val fallbackCount = imageGalleryCurrentColumns.coerceIn(3, 7) * 4
        return (startIndex until (startIndex + fallbackCount))
            .filter { it in visibleItems.indices }
    }

    fun coverPrefetchSize(): Pair<Int, Int> {
        return if (mediaType == "image") {
            val tilePx = with(density) { renderedImageTileDp.dp.toPx().roundToInt() }
            val px = imageGalleryDecodeBucketPx(tilePx, imageGalleryCurrentColumns)
            px to px
        } else {
            val widthDp = if (viewMode == LibraryViewMode.Detail) 68f else
                ((contentWidth.value - 32f - 12f * (columns - 1)) / columns).coerceAtLeast(1f)
            val widthPx = with(density) { widthDp.dp.toPx().roundToInt() }
            widthPx to (widthPx * 4f / 3f).roundToInt()
        }
    }

    fun cancelCoverPrefetches() {
        coverPrefetchJob?.cancel()
        synchronized(coverPrefetchDisposables) {
            coverPrefetchDisposables.forEach { it.dispose() }
            coverPrefetchDisposables.clear()
        }
    }

    fun cancelVisibleCoverWarmup() {
        visibleCoverWarmupJob?.cancel()
        synchronized(visibleCoverWarmupDisposables) {
            visibleCoverWarmupDisposables.forEach { it.dispose() }
            visibleCoverWarmupDisposables.clear()
        }
    }

    fun scheduleVisibleCoverWarmup(deferMs: Long = 0L) {
        if (mediaType != "image") return
        cancelVisibleCoverWarmup()
        val visibleIndices = imageGalleryWarmupMediaIndices()
        if (visibleIndices.isEmpty()) return
        val (reqWidth, reqHeight) = coverPrefetchSize()
        val itemsToLoad = visibleIndices
            .distinct()
            .mapNotNull { visibleItems.getOrNull(it) }
            .filter { item ->
                val url = coverUrl(serverUrl, item)
                url != null && !coverImageLoader.isCoverInMemory(url, reqWidth, reqHeight)
            }
        if (itemsToLoad.isEmpty()) return
        logImageGalleryPerf(
            "visible warmup scheduled count=${itemsToLoad.size} size=${reqWidth}x$reqHeight defer=$deferMs visible=${imageGalleryVisibleMediaIndices().isNotEmpty()}"
        )
        visibleCoverWarmupJob = scope.launch(Dispatchers.IO) warmup@{
            if (deferMs > 0L) delay(deferMs)
            if (!imageGalleryNetworkAllowed.get()) return@warmup
            itemsToLoad.chunked(imageGalleryCurrentColumns.coerceIn(3, 7)).forEach { chunk ->
                if (!imageGalleryNetworkAllowed.get()) return@warmup
                coroutineScope {
                    chunk.forEach { item ->
                        launch {
                            val url = coverUrl(serverUrl, item) ?: return@launch
                            val disposable = coverImageLoader.enqueue(
                                coverImageRequest(
                                    context,
                                    url,
                                    reqWidth,
                                    reqHeight,
                                    crossfadeMillis = 0,
                                    authToken = token,
                                )
                            )
                            synchronized(visibleCoverWarmupDisposables) {
                                visibleCoverWarmupDisposables.add(disposable)
                            }
                        }
                    }
                }
                delay(24L)
            }
        }
    }

    fun scheduleCoverPrefetch(deferMs: Long = if (mediaType == "image") 220L else 0L) {
        cancelCoverPrefetches()
        val (reqWidth, reqHeight) = coverPrefetchSize()
        val itemsToPrefetch = if (mediaType == "image") {
            val visibleIndices = imageGalleryVisibleMediaIndices()
            if (visibleIndices.isNotEmpty()) {
                val firstVisible = visibleIndices.minOrNull() ?: 0
                val lastVisible = visibleIndices.maxOrNull() ?: firstVisible
                val previousStart = imageGalleryLastPrefetchStart.getAndSet(firstVisible)
                val scrollingDown = firstVisible >= previousStart
                val forwardRows = when {
                    imageGalleryCurrentColumns >= 6 -> 2
                    imageGalleryCurrentColumns == 5 -> 3
                    else -> 4
                }
                val aheadCount = imageGalleryCurrentColumns * if (scrollingDown) forwardRows else 1
                val behindCount = imageGalleryCurrentColumns * if (scrollingDown) 1 else 2
                val ahead = ((lastVisible + 1)..(lastVisible + aheadCount))
                    .filter { it in visibleItems.indices }
                val behind = ((firstVisible - behindCount) until firstVisible)
                    .filter { it in visibleItems.indices }
                if (scrollingDown) {
                    ahead + behind.asReversed()
                } else {
                    behind.asReversed() + ahead
                }
                    .distinct()
                    .mapNotNull { visibleItems.getOrNull(it) }
            } else {
                val startIndex = coverPrefetchStartIndex()
                val beforeCount = (imageGalleryCurrentColumns / 2).coerceAtLeast(1)
                val afterCount = imageGalleryCurrentColumns * 3
                visibleItems
                    .drop((startIndex - beforeCount).coerceAtLeast(0))
                    .take(beforeCount + afterCount)
            }
        } else {
            val startIndex = coverPrefetchStartIndex()
            visibleItems
                .drop((startIndex - 8).coerceAtLeast(0))
                .take(64)
        }.filter { item ->
            val url = coverUrl(serverUrl, item)
            url != null && !coverImageLoader.isCoverInMemory(url, reqWidth, reqHeight)
        }
        if (itemsToPrefetch.isEmpty()) return
        if (mediaType == "image") {
            logImageGalleryPerf(
                "prefetch scheduled count=${itemsToPrefetch.size} size=${reqWidth}x$reqHeight cols=$imageGalleryCurrentColumns defer=$deferMs"
            )
        }
        coverPrefetchJob = scope.launch(Dispatchers.IO) prefetch@{
            if (deferMs > 0L) delay(deferMs)
            if (mediaType == "image" && !imageGalleryNetworkAllowed.get()) return@prefetch
            val chunkSize = if (mediaType == "image") 1 else 18
            val chunkDelay = if (mediaType == "image") 120L else 24L
            itemsToPrefetch.chunked(chunkSize).forEach { chunk ->
                if (mediaType == "image" && !imageGalleryNetworkAllowed.get()) return@prefetch
                coroutineScope {
                    chunk.forEach { item ->
                        launch {
                            val url = coverUrl(serverUrl, item) ?: return@launch
                            val disposable = coverImageLoader.enqueue(
                                coverImageRequest(
                                    context,
                                    url,
                                    reqWidth,
                                    reqHeight,
                                    crossfadeMillis = 0,
                                    authToken = token,
                                )
                            )
                            synchronized(coverPrefetchDisposables) {
                                coverPrefetchDisposables.add(disposable)
                            }
                        }
                    }
                }
                delay(chunkDelay)
            }
        }
    }

    LaunchedEffect(
        visibleItems.size,
        mediaType,
        statusFilter,
        search,
        sortFilter,
        viewMode,
        renderedImageTileDp.roundToInt(),
        imageGalleryPinching,
        imageGallerySettling
    ) {
        if (visibleItems.isEmpty()) return@LaunchedEffect
        if (mediaType == "image" && (imageGalleryPinching || imageGallerySettling)) return@LaunchedEffect
        delay(180L)
        if (mediaType == "image") {
            scheduleVisibleCoverWarmup()
            scheduleCoverPrefetch(deferMs = 420L)
        } else {
            scheduleCoverPrefetch()
        }
    }

    LaunchedEffect(listState, swipeController) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collectLatest { scrolling ->
                if (scrolling && !swipeController.isDragging) swipeController.close()
            }
    }
    LaunchedEffect(imageGridState, swipeController) {
        snapshotFlow { imageGridState.isScrollInProgress }
            .distinctUntilChanged()
            .collectLatest { scrolling ->
                if (scrolling && !swipeController.isDragging && !imageGalleryPinching) swipeController.close()
            }
    }
    // 旧的「pinch 期间每帧把 imageGridState 滚到锚点」LaunchedEffect 已删除——
    // 新模型只在 pinch 结束 swap 列数那一刻通过 scheduleImageGalleryAnchorCorrection
    // 单次复位，过程更平滑。LazyGridState 在本架构也不参与图廊渲染。
    LaunchedEffect(listState, imageGridState, mediaType) {
        snapshotFlow {
            if (mediaType == "image") imageGridState.isScrollInProgress else listState.isScrollInProgress
        }
            .distinctUntilChanged()
            .collectLatest { scrolling ->
                if (scrolling) {
                    cancelVisibleCoverWarmup()
                    cancelCoverPrefetches()
                    if (mediaType == "image") {
                        imageGalleryNetworkAllowed.set(false)
                        logImageGalleryPerf("scroll start: cancel prefetch, memory/disk only")
                    }
                } else {
                    delay(if (mediaType == "image") 180L else 120L)
                    if (mediaType == "image") {
                        imageGalleryNetworkAllowed.set(true)
                        scheduleVisibleCoverWarmup()
                        imageGalleryLoadGeneration += 1
                        logImageGalleryPerf("scroll settled: visible reload generation=$imageGalleryLoadGeneration")
                    }
                    scheduleCoverPrefetch(deferMs = if (mediaType == "image") 520L else 0L)
                }
            }
    }
    LaunchedEffect(viewMode) { swipeController.close() }
    LaunchedEffect(mediaType) {
        if (mediaType != "image") imageGalleryNetworkAllowed.set(true)
    }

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

    val serverSort = when (sortFilter) {
        "name" -> "title"
        "rating" -> "rating"
        "opened" -> "opened"
        else -> "date"
    }
    LaunchedEffect(pagingController, mediaType, debouncedSearch, serverSort, favorites, statusFilter, sourceFilter) {
        pagingController.submitQuery(
            MediaQuery(
                mediaType = mediaType,
                search = debouncedSearch,
                sort = serverSort,
                favorites = favorites || statusFilter == "favorite",
                status = statusFilter.takeUnless { it == "favorite" }.orEmpty(),
                source = sourceFilter.takeUnless { it == "all" }.orEmpty(),
            )
        )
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

    fun selectImageGalleryColumns(requested: Int) {
        if (imageGalleryPinching || imageGallerySettling) return
        val selected = requested.coerceIn(imageGalleryMinColumns, imageGalleryMaxColumns)
        val layout = imageGalleryRecyclerView?.layoutManager as? GridLayoutManager
        val first = layout?.findFirstVisibleItemPosition() ?: RecyclerView.NO_POSITION
        imageGalleryAnchor = if (first >= 0) GalleryPinchAnchor(first, layout?.findViewByPosition(first)?.top ?: 0) else null
        cancelVisibleCoverWarmup()
        cancelCoverPrefetches()
        imageGalleryStableColumns = selected
        imageGalleryCurrentColumns = selected
        galleryPrefs.galleryColumns = selected
        imageGalleryColumnsMigrated = true
        scheduleImageGalleryAnchorCorrection()
        imageGalleryAnchor = null
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            AppDrawerV2(
                serverUrl = serverUrl,
                totalCount = pagingState.totalCount,
                filters = mediaFilters,
                selectedValue = mediaType,
                selectedStatusValue = statusFilter,
                loading = loading,
                onSelected = { value ->
                    mediaType = value
                    scope.launch { drawerState.close() }
                },
                onStatusSelected = { value ->
                    statusFilter = value
                    scope.launch { drawerState.close() }
                },
                onRefresh = {
                    scope.launch { drawerState.close() }
                    load()
                },
                onSettings = {
                    scope.launch { drawerState.close() }
                    onOpenSettings()
                },
                onOpenCreators = {
                    scope.launch { drawerState.close() }
                    onOpenCreators()
                },
                onLogout = {
                    scope.launch { drawerState.close() }
                    onLogout()
                }
            )
        }
    ) {
        androidx.compose.material3.Scaffold(containerColor = androidx.compose.material3.MaterialTheme.colorScheme.background,
            topBar = {
                ShelfHeader(favorites, search, { search = it }, mediaType, mediaFilters, { mediaType = it },
                    viewMode, { viewMode = it }, filterActive = sourceFilter != "all" || statusFilter.isNotBlank() || sortFilter != "added",
                    onFilter = { filterSheetOpen = true }, onRefresh = { load() }, onMenu = { scope.launch { drawerState.open() } },
                    columns = if (mediaType == "image") imageGalleryStableColumns else columns,
                    columnOptions = if (mediaType == "image") imageGalleryMinColumns..imageGalleryMaxColumns else 1..maxLibraryColumns,
                    galleryMode = mediaType == "image",
                    onColumnsSelected = { if (mediaType == "image") selectImageGalleryColumns(it) else selectLibraryColumns(it) },
                    columnsEnabled = !imageGalleryPinching && !imageGallerySettling)
            }) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                if (mediaType == "image") {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val galleryGapDp = 2f
                        val availableWidthDp = (maxWidth.value - 4f).coerceAtLeast(1f)
                        // 列数是稳定单位；pinch 期间不变（视觉缩放走 graphicsLayer），
                        // 松手 swap 时一次性切到 targetColumns。
                        val galleryColumns = imageGalleryStableColumns
                            .coerceIn(imageGalleryMinColumns, imageGalleryMaxColumns)
                        val actualImageTileDp = imageGalleryTileForColumns(
                            availableWidthDp, galleryGapDp, galleryColumns
                        )
                        LaunchedEffect(actualImageTileDp) {
                            renderedImageTileDp = actualImageTileDp
                        }
                        LaunchedEffect(galleryColumns) {
                            imageGalleryCurrentColumns = galleryColumns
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

                        // ----------------- pinch 回调 -----------------
                        val onPinchStart: (Offset) -> Unit = { focal ->
                            imageGalleryAnchor = captureImageGalleryAnchor(focal)
                            imageGalleryPinchStartColumns = imageGalleryStableColumns
                            imageGalleryPinching = true
                            imageGallerySettling = false
                            imageGalleryInteractionsEnabled = false
                            imageGalleryNetworkAllowed.set(false)
                            cancelVisibleCoverWarmup()
                            cancelCoverPrefetches()
                            pinchFocalPx = focal
                            scope.launch { pinchVisualScale.snapTo(1f) }
                        }
                        val onPinch: (Float, Offset) -> Unit = { scale, focal ->
                            pinchFocalPx = focal
                            // 阻尼：原始 pinch 缩放×0.72，避免微小手指移动跨列数阈值
                            val damped = 1f + (scale - 1f) * 0.72f
                            // 橡皮筋：推算目标列数越界时，多余力量减半
                            val implied = imageGalleryPinchStartColumns / damped
                            val clampedImplied = implied.coerceIn(
                                imageGalleryMinColumns.toFloat(),
                                imageGalleryMaxColumns.toFloat()
                            )
                            val rubberDamped = if (implied != clampedImplied) {
                                damped + (imageGalleryPinchStartColumns / clampedImplied - damped) * 0.5f
                            } else damped
                            scope.launch {
                                pinchVisualScale.snapTo(rubberDamped.coerceIn(0.35f, 3f))
                            }
                        }
                        val onPinchEnd: () -> Unit = {
                            val finalScale = pinchVisualScale.value
                            val targetColumns = (imageGalleryPinchStartColumns / finalScale)
                                .roundToInt()
                                .coerceIn(imageGalleryMinColumns, imageGalleryMaxColumns)
                            val startTile = imageGalleryTileForColumns(
                                availableWidthDp, galleryGapDp, imageGalleryPinchStartColumns
                            )
                            val targetTile = imageGalleryTileForColumns(
                                availableWidthDp, galleryGapDp, targetColumns
                            )
                            // handoffScale：使旧网格在 swap 瞬间的视觉大小等同新网格 scale=1 的大小
                            val handoffScale = targetTile / startTile
                            imageGallerySettling = true
                            imageGalleryNetworkAllowed.set(true)
                            scope.launch {
                                // Phase 1：平滑滑到 handoff
                                pinchVisualScale.animateTo(
                                    targetValue = handoffScale,
                                    animationSpec = tween(
                                        durationMillis = 140,
                                        easing = FastOutSlowInEasing
                                    )
                                )
                                // Phase 2：同帧 swap 列数 + scale snap 回 1
                                if (targetColumns != imageGalleryStableColumns) {
                                    imageGalleryStableColumns = targetColumns
                                    galleryPrefs.galleryColumns = targetColumns
                                }
                                pinchVisualScale.snapTo(1f)
                                imageGalleryPinching = false
                                imageGallerySettling = false
                                imageGalleryInteractionsEnabled = true
                                scheduleImageGalleryAnchorCorrection()
                                imageGalleryAnchor = null
                                scheduleVisibleCoverWarmup(deferMs = 80L)
                                scheduleCoverPrefetch(deferMs = 360L)
                            }
                        }

                        // ----------------- 渲染 -----------------
                        // 4 个 header 提到 Column 顶部（不参与 pinch 缩放）。瓦片网格放
                        // graphicsLayer Box，scale 跟 pinchVisualScale，origin 跟手指焦点。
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
                            if (loading) {
                                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                                    LoadingLineV2()
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .onSizeChanged { pinchRecyclerSizePx = it }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            scaleX = pinchVisualScale.value
                                            scaleY = pinchVisualScale.value
                                            val w = pinchRecyclerSizePx.width.toFloat()
                                                .coerceAtLeast(1f)
                                            val h = pinchRecyclerSizePx.height.toFloat()
                                                .coerceAtLeast(1f)
                                            transformOrigin = TransformOrigin(
                                                (pinchFocalPx.x / w).coerceIn(0f, 1f),
                                                (pinchFocalPx.y / h).coerceIn(0f, 1f)
                                            )
                                        }
                                        .clipToBounds()
                                ) {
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
                                        interactionsEnabled = imageGalleryInteractionsEnabled && !imageGalleryPinching,
                                        playlist = visibleItems,
                                        onSearchChange = { search = it },
                                        onMediaSelected = { mediaType = it },
                                        onStatusSelected = { statusFilter = it },
                                        onOpenFilters = { filterSheetOpen = true },
                                        onViewModeSelected = { viewMode = it },
                                        onMenu = { scope.launch { drawerState.open() } },
                                        onRefresh = { load() },
                                        onRetry = { pagingController.retry() },
                                        onRecycler = { imageGalleryRecyclerView = it },
                                        onBackTopVisible = { visible ->
                                            imageGalleryBackTopVisible = visible
                                        },
                                        inlineHeaders = false,
                                        pinchZoomEnabled = true,
                                        onPinchStart = onPinchStart,
                                        onPinch = onPinch,
                                        onPinchEnd = onPinchEnd,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }

                                // HE OP 浮动列数 pill — 底部居中
                                if (!imageGalleryPinching && !imageGallerySettling) {
                                    ColsPill(
                                        currentColumns = imageGalleryStableColumns,
                                        onColumnsChange = ::selectImageGalleryColumns,
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = 22.dp),
                                    )
                                }

                                if (
                                    !imageGalleryPinching &&
                                    !imageGallerySettling &&
                                    drawerState.currentValue == DrawerValue.Closed
                                ) {
                                    val drawerBridgeOpenDistancePx = with(density) { 28.dp.toPx() }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterStart)
                                            .fillMaxHeight()
                                            .width(40.dp)
                                            .pointerInput(drawerBridgeOpenDistancePx) {
                                                awaitEachGesture {
                                                    val down = awaitFirstDown(requireUnconsumed = false)
                                                    val start = down.position
                                                    var opened = false
                                                    while (true) {
                                                        val event = awaitPointerEvent()
                                                        val change = event.changes.firstOrNull { it.id == down.id }
                                                            ?: break
                                                        val dx = change.position.x - start.x
                                                        val dy = change.position.y - start.y
                                                        if (
                                                            !opened &&
                                                            dx > drawerBridgeOpenDistancePx &&
                                                            abs(dx) > abs(dy) * 1.05f
                                                        ) {
                                                            opened = true
                                                            scope.launch { drawerState.open() }
                                                        }
                                                        if (!change.pressed) break
                                                    }
                                                }
                                            }
                                    )
                                }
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
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (spotlight != null) item(key = "spotlight") {
                        ShelfSpotlight(spotlight, serverUrl, token) { onOpenDetail(spotlight.id) }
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
                                        ShelfTile(item, serverUrl, token, viewMode, swipeController,
                                            onOpen = { onOpenDetail(item.id) },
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
                        onSortSelected = { sortFilter = it },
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

