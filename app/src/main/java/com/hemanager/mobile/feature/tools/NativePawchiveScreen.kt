@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.hemanager.mobile.feature.tools

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.hemanager.mobile.ui.theme.GeistMono
import com.hemanager.mobile.ui.theme.NotoSansSC
import com.hemanager.mobile.ui.theme.Oxanium
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun NativePawchiveScreen(server: String, token: String, onBack: () -> Unit, onLogout: () -> Unit) {
    val state = rememberNativeActions(server, token, onLogout)
    val navigationKey = remember(server, token) { pawchiveNavigationKey(server, token) }
    val navigation: PawchiveNavigationViewModel = viewModel(key = navigationKey)
    var connected by remember { mutableStateOf(false) }
    var favorites by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var search by rememberSaveable { mutableStateOf("") }
    var applied by rememberSaveable { mutableStateOf("") }
    var advancedSearch by rememberSaveable { mutableStateOf(false) }
    var service by rememberSaveable { mutableStateOf("") }
    var creatorId by rememberSaveable { mutableStateOf("") }
    var serviceInput by rememberSaveable { mutableStateOf("") }
    var creatorInput by rememberSaveable { mutableStateOf("") }
    var tagInput by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf("all") }
    var posts by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var cursor by remember { mutableStateOf("") }
    // Cursor endpoints cannot seek to unseen pages. Keep loaded ranges for instant backtracking.
    var postStarts by remember { mutableStateOf(listOf(0)) }
    var postPage by remember { mutableIntStateOf(0) }
    var more by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    val openedJson = navigation.openedJson
    val opened = remember(openedJson) { openedJson?.let(::JSONObject) }
    var jobs by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var tab by rememberSaveable { mutableStateOf("browse") }
    var expandedJob by rememberSaveable { mutableStateOf("") }
    var jobDetail by remember { mutableStateOf<JSONObject?>(null) }

    suspend fun loadFavorites() {
        favorites = if (connected) state.api.get("/external/pawchive/account/favorites").optJSONArray("items").objects() else emptyList()
    }

    suspend fun loadJobs() {
        jobs = state.api.get("/external/pawchive/downloads").optJSONArray("items").objects()
        if (expandedJob.isNotBlank()) jobDetail = state.api.get("/external/pawchive/downloads/${encoded(expandedJob)}")
    }

    suspend fun browse(append: Boolean = false) {
        if (!append) {
            postStarts = listOf(0)
            postPage = 0
        }
        if (creatorId.isBlank() && applied.length < 3) {
            posts = emptyList()
            cursor = ""
            more = false
            return
        }
        val requestCreator = creatorId
        val requestQuery = applied
        val response = state.api.get(
            query(
                "/external/pawchive/posts",
                "q" to applied,
                "service" to service,
                "creator_id" to creatorId,
                "tag" to if (creatorId.isNotBlank()) tag else "",
                "media_type" to type,
                "cursor" to if (append) cursor else ""
            )
        )
        if (requestCreator != creatorId || requestQuery != applied) return
        val fresh = response.optJSONArray("items").objects()
        val combined = (if (append) posts + fresh else fresh).distinctBy { it.text("post_key") }
        if (append && combined.size > posts.size && posts.isNotEmpty()) {
            postStarts = postStarts + posts.size
            postPage = postStarts.lastIndex
        }
        posts = combined
        cursor = response.text("next_cursor")
        more = response.optBoolean("has_more")
        state.message = response.optJSONArray("warnings")?.let { a -> (0 until a.length()).joinToString("\n") { a.optString(it) } }.orEmpty()
        if (!append) selected = emptySet()
    }

    suspend fun refresh() {
        connected = state.api.get("/external/pawchive/account/status").optBoolean("connected")
        loadJobs()
        loadFavorites()
        if (creatorId.isNotBlank() || applied.isNotBlank()) browse()
    }

    fun selection(post: JSONObject, keys: List<String>? = null) = obj(
        "service" to post.text("service"),
        "creator_id" to post.text("creator_id"),
        "post_id" to post.text("post_id"),
        "attachment_keys" to keys?.let { JSONArray(it) }
    )

    fun download(selections: List<JSONObject>) {
        state.run {
            val body = obj("selections" to JSONArray(selections))
            val preview = state.api.send("/external/pawchive/downloads/preview", body)
            val count = preview.optInt("supported") - preview.optInt("already_downloaded")
            require(count > 0) { "所选内容没有待下载的受支持附件" }
            state.confirm("将 ${preview.optInt("selected_posts")} 篇帖子中的 $count 个附件下载入库；跳过 ${preview.optInt("unsupported")} 个不支持的附件。") {
                state.api.send("/external/pawchive/downloads", body)
                selected = emptySet()
                loadJobs()
                state.message = "下载任务已提交"
            }
        }
    }

    LaunchedEffect(Unit) { state.run { refresh() } }

    NativePoll(tab, tab == "downloads" && jobs.any { activeJob(it) }) {
        try {
            loadJobs()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state.error = e.message ?: "下载任务更新失败"
        }
    }

    var accountOpen by rememberSaveable { mutableStateOf(false) }
    var grid by rememberSaveable { mutableStateOf(true) }
    val authorsScroll = rememberLazyListState()
    val resultsScroll = rememberLazyListState()
    val jobsScroll = rememberLazyListState()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val results = creatorId.isNotBlank() || applied.isNotBlank()
    val isDownloads = tab == "downloads"

    fun reset() {
        service = ""
        creatorId = ""
        applied = ""
        search = ""
        tag = ""
        posts = emptyList()
        selected = emptySet()
        advancedSearch = false
        serviceInput = ""
        creatorInput = ""
        tagInput = ""
        more = false
        state.error = ""
        state.message = ""
    }

    fun back() {
        when {
            isDownloads -> tab = "browse"
            accountOpen -> accountOpen = false
            results || advancedSearch -> reset()
            else -> onBack()
        }
    }

    fun submit() {
        focus.clearFocus()
        state.run {
            val queryText = search.trim()
            val path = android.net.Uri.parse(queryText).pathSegments.orEmpty()
            if (path.size >= 3 && path[1] == "user") {
                service = path[0]
                creatorId = path[2]
                tag = ""
                applied = ""
            } else {
                require(queryText.isBlank() || queryText.length >= 3) { "关键词至少 3 个字符" }
                require(!advancedSearch || creatorInput.isBlank() == serviceInput.isBlank()) { "请同时填写服务和作者 ID" }
                service = if (advancedSearch) serviceInput.trim() else ""
                creatorId = if (advancedSearch) creatorInput.trim() else ""
                tag = if (advancedSearch) tagInput.trim() else ""
                applied = queryText
            }
            posts = emptyList()
            more = false
            selected = emptySet()
            browse()
            resultsScroll.scrollToItem(0)
        }
    }

    fun favorite(serviceName: String, id: String) = favorites.any {
        it.text("service") == serviceName && it.text("creator_id") == id
    }

    fun toggleFavorite(serviceName: String, id: String) {
        val remove = favorite(serviceName, id)
        val action: suspend () -> Unit = {
            state.api.request("/external/pawchive/account/favorites/${encoded(serviceName)}/${encoded(id)}",
                if (remove) "DELETE" else "PUT")
            loadFavorites()
        }
        if (remove) state.confirm("从喜欢的作者中移除该作者？", action) else state.run(block = action)
    }

    val authors = com.hemanager.mobile.ui.host.rememberPages(favorites)
    val tasks = com.hemanager.mobile.ui.host.rememberPages(jobs)
    val visiblePosts = if (!results || posts.isEmpty()) emptyList() else
        posts.subList(postStarts[postPage], postStarts.getOrNull(postPage + 1) ?: posts.size)
    if (opened != null) {
        NativePawchivePost(state, navigation, opened, type, navigation::closePost, { p, keys -> download(listOf(selection(p, keys))) })
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = if (grid) maxWidth.columns(210) else 1
        val scroll = if (isDownloads) jobsScroll else if (results) resultsScroll else authorsScroll
        NativeScene("Pawchive", state, ::back, { state.run { refresh() } }, listState = scroll, pagination = {
            when {
                isDownloads -> tasks.Controls(!state.busy) { jobsScroll.requestScrollToItem(0) }
                !results -> authors.Controls(!state.busy) { authorsScroll.requestScrollToItem(0) }
                else -> NativePagination(postPage, postStarts.size + (if (more) 1 else 0), 1, !state.busy) { next ->
                    if (next in postStarts.indices) {
                        postPage = next
                        resultsScroll.requestScrollToItem(0)
                    } else state.run {
                        browse(true)
                        resultsScroll.scrollToItem(0)
                    }
                }
            }
        }, footer = {
            if (selected.isNotEmpty() && !isDownloads) {
                Surface(color = ToolPalette.surface) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { selected = emptySet() }) { Text("清空选择") }
                        Button(onClick = { download(posts.filter { it.text("post_key") in selected }.map { selection(it) }) },
                            enabled = !state.busy) { Text("下载选中的 ${selected.size} 篇帖子") }
                    }
                }
            }
        }) {
            item {
                CollectionTabs(tab, listOf("browse" to "作者与帖子", "downloads" to "下载任务")) {
                    focus.clearFocus()
                    tab = it
                }
            }
            if (!isDownloads) {
                if (creatorId.isNotBlank()) item {
                    val name = posts.firstOrNull()?.text("creator_name").orEmpty().ifBlank {
                        favorites.firstOrNull { it.text("service") == service && it.text("creator_id") == creatorId }
                            ?.text("creator_name").orEmpty().ifBlank { creatorId }
                    }
                    Surface(shape = RoundedCornerShape(20.dp), color = ToolPalette.surface) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(Catalog.Paw.gradient),
                                contentAlignment = Alignment.Center) {
                                Text(name.take(1), color = Color.White, fontWeight = FontWeight.Bold)
                                CollectionImage(state.api, "/external/pawchive/creator-image/icons/${encoded(service)}/${encoded(creatorId)}",
                                    Modifier.matchParentSize())
                            }
                            Column(Modifier.weight(1f)) {
                                Text(name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Text(service, color = ToolPalette.secondaryText, style = MaterialTheme.typography.bodySmall)
                            }
                            if (connected) IconButton(onClick = { toggleFavorite(service, creatorId) }, enabled = !state.busy) {
                                val liked = favorite(service, creatorId)
                                Icon(if (liked) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                                    if (liked) "取消喜欢作者" else "喜欢作者", tint = ToolPalette.rose)
                            }
                        }
                    }
                } else item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CollectionSearch(search, "作者、关键词或网址", { search = it }, Modifier.weight(1f), !state.busy, ::submit)
                        FilledTonalIconButton(onClick = ::submit, enabled = !state.busy) {
                            Icon(Icons.Outlined.ArrowForward, "搜索")
                        }
                        IconButton(onClick = { accountOpen = !accountOpen }) {
                            Icon(Icons.Outlined.AccountCircle, if (connected) "账号已连接" else "连接账号",
                                tint = if (connected) ToolPalette.green else ToolPalette.secondaryText)
                        }
                    }
                }
                if (accountOpen || (!connected && !results && !state.busy)) item {
                    NativeSection("Pawchive 账号") {
                        if (connected) {
                            TextButton(onClick = {
                                state.confirm("退出 Pawchive 账号？") {
                                    state.api.request("/external/pawchive/account/session", "DELETE")
                                    connected = false
                                    favorites = emptyList()
                                }
                            }, enabled = !state.busy) { Text("退出 Pawchive") }
                        } else {
                            NativeField("用户名", username, { username = it }, enabled = !state.busy)
                            NativeField("密码", password, { password = it }, secret = true, enabled = !state.busy)
                            Button(
                                onClick = {
                                    state.run {
                                        try {
                                            state.api.send("/external/pawchive/account/login", obj("username" to username, "password" to password))
                                            connected = true
                                            loadFavorites()
                                            username = ""
                                        } finally {
                                            password = ""
                                        }
                                    }
                                },
                                enabled = !state.busy && username.isNotBlank() && password.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ToolPalette.accent,
                                    contentColor = ToolPalette.onAccent
                                ),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("连接账号", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CollectionTabs(type, listOf("all" to "全部", "image" to "图片", "video" to "视频")) {
                            if (!state.busy) {
                                type = it
                                if (results) state.run { browse() }
                            }
                        }
                        CollectionHeading(if (results) "帖子" else "喜欢的作者", if (results) posts.size else favorites.size) {
                            IconButton(onClick = {
                                serviceInput = service
                                creatorInput = creatorId
                                tagInput = tag
                                advancedSearch = !advancedSearch
                            }) {
                                Icon(Icons.Outlined.Tune, "按服务和作者 ID 查找",
                                    tint = if (advancedSearch) ToolPalette.accent else ToolPalette.secondaryText)
                            }
                            LayoutToggle(grid) { grid = !grid }
                        }
                    }
                }
                if (advancedSearch) item {
                    NativeSection("作者筛选") {
                        NativeField("服务", serviceInput, { serviceInput = it }, enabled = !state.busy)
                        NativeField("作者 ID", creatorInput, { creatorInput = it }, enabled = !state.busy)
                        NativeField("作者标签", tagInput, { tagInput = it }, enabled = !state.busy)
                        Button(onClick = ::submit, enabled = !state.busy) { Text("应用筛选") }
                    }
                }
                if (results) item {
                    TextButton(onClick = ::reset, enabled = !state.busy) {
                        Icon(Icons.Outlined.ChevronLeft, null)
                        Text("返回喜欢的作者")
                    }
                }
                if (creatorId.isBlank()) {
                    val creators = if (!results) authors.items else visiblePosts.distinctBy { it.text("service") + ":" + it.text("creator_id") }
                    collectionRows(creators, columns, { "creator:${it.text("service")}:${it.text("creator_id")}" }) { c ->
                        val provider = c.text("service")
                        val id = c.text("creator_id")
                        PawCreator(state.api, c, grid, favorite(provider, id), connected, !state.busy,
                            toggle = { toggleFavorite(provider, id) }) {
                            state.run {
                                service = provider
                                creatorId = id
                                applied = ""
                                tag = ""
                                search = ""
                                advancedSearch = false
                                posts = emptyList()
                                accountOpen = false
                                selected = emptySet()
                                more = false
                                browse()
                                resultsScroll.scrollToItem(0)
                            }
                        }
                    }
                }
                if (!state.busy && state.error.isBlank() && posts.isEmpty() && (results || favorites.isEmpty())) item {
                    CollectionEmpty(if (results) "没有匹配的帖子" else "还没有喜欢的作者", Catalog.Paw.icon,
                        "输入至少 3 个字符，或粘贴作者网址")
                }
                collectionRows(visiblePosts, columns, { it.text("post_key") }) { post ->
                    val id = post.text("post_key")
                    PawPost(state.api, post, grid, id in selected, !state.busy, toggle = {
                        when {
                            id in selected -> selected = selected - id
                            selected.size < 20 -> selected = selected + id
                            else -> state.message = "每次最多选择 20 篇帖子"
                        }
                    }) {
                        state.run {
                            navigation.openPost(state.api.get("/external/pawchive/posts/${encoded(post.text("service"))}/${encoded(post.text("creator_id"))}/${encoded(post.text("post_id"))}").toString())
                        }
                    }
                }
            } else {
                if (jobs.isEmpty() && !state.busy) item { CollectionEmpty("暂无下载任务", Icons.Outlined.Download) }
                items(tasks.items, key = { it.text("job_id") }) { j ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        JobStatus(j)
                        NativeSection("附件状态") {
                            TextButton(
                                onClick = {
                                    state.run {
                                        expandedJob = j.text("job_id")
                                        jobDetail = state.api.get("/external/pawchive/downloads/${encoded(expandedJob)}")
                                    }
                                },
                                enabled = !state.busy
                            ) {
                                Text("查看附件状态", color = ToolPalette.accent)
                            }
                            val files = com.hemanager.mobile.ui.host.rememberPages(
                                (if (expandedJob == j.text("job_id")) jobDetail else j)?.optJSONArray("attachments").objects(),
                                j.text("job_id"))
                            files.Controls()
                            files.items.forEach { a ->
                                Text(
                                    "${a.text("filename")} · ${statusName(a.text("status"))}${if (a.text("error").isNotBlank()) "\n${a.text("error")}" else ""}",
                                    fontSize = 12.sp,
                                    fontFamily = GeistMono,
                                    color = ToolPalette.secondaryText
                                )
                            }
                            if (activeJob(j)) {
                                OutlinedButton(
                                    onClick = {
                                        state.confirm("取消此下载任务？") {
                                            state.api.send("/external/pawchive/downloads/${encoded(j.text("job_id"))}/cancel")
                                            loadJobs()
                                        }
                                    },
                                    enabled = !state.busy,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("取消任务")
                                }
                            } else if (j.text("status") in setOf("failed", "canceled", "interrupted")) {
                                Button(
                                    onClick = {
                                        state.run {
                                            state.api.send("/external/pawchive/downloads/${encoded(j.text("job_id"))}/retry")
                                            loadJobs()
                                        }
                                    },
                                    enabled = !state.busy,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("重试未完成附件")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NativePawchivePost(
    state: NativeActions,
    navigation: PawchiveNavigationViewModel,
    post: JSONObject,
    type: String,
    onBack: () -> Unit,
    download: (JSONObject, List<String>?) -> Unit
) {
    val attachments = post.optJSONArray("attachments").objects().filter {
        it.text("availability") == "playable" && (type == "all" || it.text("media_type") == type)
    }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    val unavailable = com.hemanager.mobile.ui.host.rememberPages(
        post.optJSONArray("attachments").objects().filter { it.text("availability") != "playable" }, post.text("post_key"))
    val viewer = navigation.viewerIndex
    val pages = com.hemanager.mobile.ui.host.rememberPages(attachments, post.text("post_key"))
    val scroll = rememberLazyListState()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = maxWidth.columns(144)
        NativeScene("帖子附件", state, onBack, { state.run {
            navigation.openPost(state.api.get("/external/pawchive/posts/${encoded(post.text("service"))}/${encoded(post.text("creator_id"))}/${encoded(post.text("post_id"))}").toString())
        } }, listState = scroll, pagination = { pages.Controls { scroll.requestScrollToItem(0) } }) {
            item {
                NativeSection(post.text("title", "帖子")) {
                    Text("${post.text("creator_name")} · ${attachments.size} 个可播放附件",
                        color = ToolPalette.secondaryText, fontSize = 13.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { navigation.showAttachment(0) }, enabled = attachments.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(containerColor = ToolPalette.accent, contentColor = ToolPalette.onAccent),
                            shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.PlayArrow, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("开始阅读", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(onClick = { download(post, if (selected.isEmpty()) null else selected.toList()) },
                            enabled = !state.busy, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) {
                            Text(if (selected.isEmpty()) "下载整篇帖子" else "下载所选 ${selected.size} 项")
                        }
                    }
                    Text("轻点封面进入全屏阅读；勾选附件可批量下载。", color = ToolPalette.secondaryText, fontSize = 12.sp)
                }
            }

            items(pages.items.chunked(columns), key = { it.first().text("attachment_key") }) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { a ->
                        val position = attachments.indexOf(a)
                        val shape = RoundedCornerShape(16.dp)
                        val checked = a.text("attachment_key") in selected
                        Column(Modifier.weight(1f).clip(shape).background(ToolPalette.surface)
                            .border(1.dp, if (checked) ToolPalette.accent else ToolPalette.border, shape)) {
                            Box(Modifier.fillMaxWidth().aspectRatio(0.78f).background(ToolPalette.inset)
                                .clickable { navigation.showAttachment(position) }, contentAlignment = Alignment.Center) {
                                val ref = a.text("preview_ref", a.text("stream_ref"))
                                AsyncImage(
                                    model = ImageRequest.Builder(LocalContext.current)
                                        .data(state.api.origin + "/external/pawchive/media/" + encoded(ref))
                                        .addHeader("Authorization", "Bearer ${state.api.token}").crossfade(true).build(),
                                    contentDescription = if (a.text("media_type") == "video") "播放视频" else "全屏查看",
                                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                Surface(color = ToolPalette.page.copy(alpha = 0.9f), shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
                                    Text("${position + 1}", Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        color = ToolPalette.text, fontFamily = GeistMono, fontSize = 12.sp)
                                }
                                if (a.text("media_type") == "video") {
                                    Surface(color = ToolPalette.page.copy(alpha = 0.8f), shape = CircleShape) {
                                        Icon(Icons.Default.PlayArrow, null, tint = ToolPalette.text, modifier = Modifier.padding(12.dp).size(24.dp))
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(a.text("filename"), Modifier.weight(1f), color = ToolPalette.text,
                                    fontSize = 12.sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Checkbox(checked = checked,
                                    onCheckedChange = { yes ->
                                        selected = if (yes) selected + a.text("attachment_key") else selected - a.text("attachment_key")
                                    }, enabled = !state.busy,
                                    modifier = Modifier.semantics { contentDescription = "选择下载 ${a.text("filename")}" },
                                    colors = CheckboxDefaults.colors(checkedColor = ToolPalette.accent, checkmarkColor = ToolPalette.onAccent))
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (pages.page == 0 && unavailable.total > 24) item { unavailable.Controls() }
            if (pages.page == 0) unavailable.items.forEach { a ->
                item { Text("${a.text("filename")} · 暂不支持预览", color = ToolPalette.secondaryText, fontSize = 12.sp) }
            }
        }
    }
    if (viewer >= 0 && attachments.isNotEmpty()) {
        NativeAttachmentViewer(state.api, attachments, viewer, navigation::showAttachment, navigation::closeReader)
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun NativeVideo(api: NativeApi, path: String, modifier: Modifier, autoplay: Boolean = false, onEnded: () -> Unit = {}) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val ended by rememberUpdatedState(onEnded)
    var error by remember(path) { mutableStateOf("") }
    val player = remember(api.origin, path) {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(
                    DefaultHttpDataSource.Factory()
                        .setDefaultRequestProperties(mapOf("Authorization" to "Bearer ${api.token}"))
                )
            )
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(api.origin + path))
                prepare()
                playWhenReady = autoplay
            }
    }

    LaunchedEffect(player, autoplay) { player.playWhenReady = autoplay }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) ended()
            }

            override fun onPlayerError(e: androidx.media3.common.PlaybackException) {
                error = "播放失败：${e.errorCodeName}"
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    DisposableEffect(owner, player) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) player.pause()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    Box(modifier) {
        AndroidView(
            factory = { PlayerView(it).apply { this.player = player } },
            modifier = Modifier.fillMaxSize(),
            onRelease = { it.player = null }
        )
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
    }
}
