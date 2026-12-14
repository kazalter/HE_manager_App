package com.hemanager.mobile.feature.creators

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import com.hemanager.mobile.ApiClient
import com.hemanager.mobile.Creator
import com.hemanager.mobile.CreatorDetail
import com.hemanager.mobile.feature.library.openItem
import com.hemanager.mobile.feature.library.readableError
import com.hemanager.mobile.ui.host.LocalHostUiController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun CreatorsScreen(
    serverUrl: String,
    token: String,
    onBack: () -> Unit,
    onLogout: () -> Unit,
) {
    val context = LocalContext.current
    val hostUiController = LocalHostUiController.current
    val scope = rememberCoroutineScope()
    val typeFilters = remember { listOf("all" to "全部", "x" to "X 作者", "artist" to "漫画作者") }
    val listState = rememberLazyGridState()
    var typeFilter by rememberSaveable { mutableStateOf("all") }
    var creators by remember { mutableStateOf<List<Creator>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var listRequest by remember { mutableStateOf(0) }
    var listJob by remember { mutableStateOf<Job?>(null) }
    var selected by remember { mutableStateOf<Creator?>(null) }
    // 只持久化 creator key；Creator / CreatorDetail 不存 Parcelable，重建时再去 fetch。
    var selectedCreatorKey by rememberSaveable { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<CreatorDetail?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var detailRequest by remember { mutableStateOf(0) }
    var detailJob by remember { mutableStateOf<Job?>(null) }
    var unauthorizedHandled by remember { mutableStateOf(false) }

    fun handleUnauthorized(error: Throwable): Boolean {
        if (error !is ApiClient.UnauthorizedException) return false
        if (!unauthorizedHandled) {
            unauthorizedHandled = true
            Toast.makeText(context, readableError(error), Toast.LENGTH_LONG).show()
            onLogout()
        }
        return true
    }

    fun loadList() {
        listJob?.cancel()
        val rid = listRequest + 1
        val requestedType = typeFilter
        listRequest = rid
        loading = true
        error = null
        listJob = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    ApiClient(serverUrl, token).getCreators(requestedType, "", "count")
                }
                if (listRequest == rid) creators = result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (listRequest == rid && !handleUnauthorized(failure)) error = readableError(failure)
            } finally {
                if (listRequest == rid) loading = false
            }
        }
    }

    fun loadDetail(c: Creator) {
        detailJob?.cancel()
        val rid = detailRequest + 1
        detailRequest = rid
        detailLoading = true
        detailError = null
        detailJob = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { ApiClient(serverUrl, token).getCreatorDetail(c.key) }
                if (detailRequest == rid && selected?.key == c.key) detail = result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (detailRequest == rid && selected?.key == c.key && !handleUnauthorized(failure)) {
                    detailError = readableError(failure)
                }
            } finally {
                if (detailRequest == rid && selected?.key == c.key) detailLoading = false
            }
        }
    }

    fun openCreator(c: Creator) {
        selected = c
        selectedCreatorKey = c.key
        detail = null
        loadDetail(c)
    }

    fun closeCreator() {
        detailRequest++
        detailJob?.cancel()
        selected = null
        selectedCreatorKey = null
        detail = null
        detailError = null
        detailLoading = false
    }

    // 隐藏状态栏：本屏幕独享沉浸感
    DisposableEffect(hostUiController) {
        hostUiController.setCreatorsScreenActive(true)
        onDispose {
            hostUiController.setCreatorsScreenActive(false)
        }
    }

    LaunchedEffect(typeFilter) { loadList() }
    // Activity 重建后恢复打开的创作者
    LaunchedEffect(creators, selectedCreatorKey) {
        if (selected == null && selectedCreatorKey != null) {
            creators.firstOrNull { it.key == selectedCreatorKey }?.let { openCreator(it) }
        }
    }
    BackHandler {
        if (selected != null) closeCreator() else onBack()
    }

    val creatorPages = com.hemanager.mobile.ui.host.rememberPages(creators, typeFilter)
    val current = selected
    if (current == null) {
        CreatorsListView(
            serverUrl = serverUrl,
            token = token,
            pages = creatorPages,
            loading = loading,
            error = error,
            onRetry = ::loadList,
            typeFilter = typeFilter,
            typeFilters = typeFilters,
            onTypeFilterChange = { next ->
                if (typeFilter != next) {
                    typeFilter = next
                    listState.requestScrollToItem(0)
                }
            },
            listState = listState,
            onBack = onBack,
            onCreatorClick = ::openCreator,
        )
    } else {
        val currentDetail = detail
        CreatorDetailView(
            serverUrl = serverUrl,
            token = token,
            creator = current,
            detail = currentDetail,
            detailLoading = detailLoading,
            detailError = detailError,
            onRetry = { loadDetail(current) },
            onBack = ::closeCreator,
            onMediaClick = { item ->
                openItem(context, item, serverUrl, token, false, currentDetail?.media.orEmpty())
            },
        )
    }
}
