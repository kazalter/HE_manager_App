package com.hemanager.mobile

import android.os.Bundle
import android.view.ViewConfiguration
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.fillMaxSize
import com.hemanager.mobile.ui.host.AdaptiveAppNavigation
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.recyclerview.widget.RecyclerView
import androidx.compose.runtime.CompositionLocalProvider
import com.hemanager.mobile.data.HePrefs
import com.hemanager.mobile.data.AppThemeMode
import com.hemanager.mobile.feature.creators.CreatorsScreen
import com.hemanager.mobile.feature.library.LibraryScreenV2
import com.hemanager.mobile.feature.login.LoginScreen
import com.hemanager.mobile.feature.settings.SettingsScreen
import com.hemanager.mobile.feature.tools.ToolsScreen
import com.hemanager.mobile.ui.theme.HeColors
import com.hemanager.mobile.ui.host.rememberRetainedScreenLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hemanager.mobile.ui.components.LocalCoverImageLoader
import com.hemanager.mobile.ui.host.HostUiController
import com.hemanager.mobile.ui.host.LocalHostUiController
import com.hemanager.mobile.ui.theme.ArchiveTheme
import java.util.WeakHashMap
import kotlin.math.abs
import com.hemanager.mobile.ui.host.GalleryPinchTouchListener

class MainActivity : ComponentActivity(), HostUiController {
    private val coverImageLoader: ImageLoader by lazy {
        ImageLoader.Builder(this)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.24)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_cover_cache"))
                    .maxSizeBytes(HePrefs(this).coverCacheSizeMb.toLong() * 1024L * 1024L)
                    .build()
            }
            .build()
    }


    /** 是否当前在「创作者」全屏页面上。CreatorsScreen 通过 HostUiController 控制。 */
    @Volatile
    private var creatorsScreenActive: Boolean = false

    private var webStageFullscreen = false

    /** 图廊每个 RecyclerView 注册的 pinch OnItemTouchListener，WeakHashMap 防止
     *  RecyclerView 被销毁后我们还持有强引用造成内存泄漏。 */
    private val imageGalleryPinchTouchListeners =
        WeakHashMap<RecyclerView, GalleryPinchTouchListener>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT

        // 刘海/挖孔屏：永远不让内容延伸进 cutout 区域。各 OEM 默认值不统一（状态栏隐藏后内容
        // 可能滑到挖孔下面），显式钉死成 NEVER，挖孔区会保留一条背景色窄边而不是覆盖 UI。
        // Android 15 (API 35+) 强制 edge-to-edge，使用 NEVER 会与 WindowInsetsAnimation 冲突
        // 导致软键盘 insets 计算异常，仅在 Android 15 以下系统设置。
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P &&
            android.os.Build.VERSION.SDK_INT < 35
        ) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
            }
        }

        setContent {
            val appearancePrefs = remember { HePrefs(this) }
            var themeMode by remember { mutableStateOf(appearancePrefs.themeMode) }
            val dark = themeMode.isDark(androidx.compose.foundation.isSystemInDarkTheme())
            CompositionLocalProvider(
                LocalCoverImageLoader provides coverImageLoader,
                LocalHostUiController provides this,
            ) {
                ArchiveTheme(themeMode) {
                    val light = !dark
                    androidx.compose.runtime.SideEffect {
                        WindowInsetsControllerCompat(window, window.decorView).apply {
                            isAppearanceLightStatusBars = light
                            isAppearanceLightNavigationBars = light
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxSize()
                            .imePadding()
                            .semantics {
                                contentDescription = "应用主题"
                                stateDescription = if (dark) "深色主题" else "浅色主题"
                            },
                        color = MaterialTheme.colorScheme.background
                    ) {
                        HeManagerApp(themeMode) { next ->
                            appearancePrefs.themeMode = next
                            themeMode = next
                        }
                    }
                }
            }
        }

        // 状态栏只在库主页等场景显示；创作者页面进入时由 CreatorsScreen 自己切隐藏。
        // 这里按当前 creatorsScreenActive（默认 false）应用一次初始状态。
        setStatusBarHidden(creatorsScreenActive)
    }

    override fun setCreatorsScreenActive(active: Boolean) {
        creatorsScreenActive = active
        applySystemBars()
    }

    override fun setWebStageFullscreen(active: Boolean) {
        webStageFullscreen = active
        applySystemBars()
    }

    private fun applySystemBars() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (webStageFullscreen) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.navigationBars())
            setStatusBarHidden(creatorsScreenActive)
        }
    }

    /** 显示或隐藏顶部状态栏（仅本 Activity 的 window）。隐藏时支持顶部下滑短暂显示。 */
    private fun setStatusBarHidden(hidden: Boolean) {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (hidden) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.statusBars())
        } else {
            controller.show(WindowInsetsCompat.Type.statusBars())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemBars()
    }

    // ------------------------------------------------------------------------
    // 图廊 pinch 缩放：原生 RecyclerView OnItemTouchListener
    // ------------------------------------------------------------------------
    // 比 Compose 的 awaitEachGesture 修饰符更响应——不走 Compose 的事件管线，
    // 直接在 RecyclerView 层拦截，配合 requestDisallowInterceptTouchEvent 阻止
    // 父级抢走双指。
    //
    // 该方法被 Gallery 模块通过 (context as MainActivity).setImageGalleryPinchTouchListener(...)
    // 调用。enabled=false 时移除已注册的监听。
    //
    // 回调语义：
    //   onPinchStart(focal): 第二指落下，传入两指中点（RecyclerView 局部坐标）
    //   onPinch(scale, focal): 持续两指移动；scale = currentDistance / startDistance，已 clamp 到 [0.45, 2.40]
    //   onPinchEnd(): 任一指抬起或取消
    override fun setImageGalleryPinchTouchListener(
        recyclerView: RecyclerView,
        enabled: Boolean,
        onPinchStart: (Offset) -> Unit,
        onPinch: (Float, Offset) -> Unit,
        onPinchEnd: () -> Unit
    ) {
        if (!enabled) {
            imageGalleryPinchTouchListeners.remove(recyclerView)?.let { listener ->
                listener.cancel()
                recyclerView.removeOnItemTouchListener(listener)
            }
            return
        }
        val listener = imageGalleryPinchTouchListeners.getOrPut(recyclerView) {
            GalleryPinchTouchListener(recyclerView)
                .also { recyclerView.addOnItemTouchListener(it) }
        }
        listener.updateCallbacks(onPinchStart, onPinch, onPinchEnd)
    }

    @Composable
    private fun HeManagerApp(themeMode: AppThemeMode, onThemeModeChange: (AppThemeMode) -> Unit) {
        val prefs = remember { HePrefs(this) }
        var serverUrl by remember { mutableStateOf(prefs.serverUrl) }
        var token by remember { mutableStateOf(prefs.token) }
        var serverHistory by remember { mutableStateOf(prefs.serverHistory) }

        if (serverUrl.isBlank() || token.isBlank()) {
            LoginScreen(
                initialServer = serverUrl,
                serverHistory = serverHistory,
                onRemoveServer = {
                    prefs.removeServerHistory(it)
                    serverHistory = prefs.serverHistory
                },
                onLoggedIn = { nextServer, nextToken ->
                    serverUrl = nextServer
                    token = nextToken
                    prefs.saveCredentials(nextServer, nextToken)
                    serverHistory = prefs.serverHistory
                }
            )
        } else androidx.compose.runtime.key(serverUrl, token) {
            val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
            val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
            fun dismissInput() { focusManager.clearFocus(); keyboard?.hide() }
            var tab by androidx.compose.runtime.saveable.rememberSaveable(serverUrl, token) { mutableStateOf(0) }
            val saved = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            var moreRoute by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
            var discoverRoute by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
            val logout = { dismissInput(); prefs.clearToken(); token = "" }
            val accountState = com.hemanager.mobile.feature.tools.rememberNativeActions(serverUrl, token, logout)
            var account by remember(serverUrl, token) { mutableStateOf<org.json.JSONObject?>(null) }
            val refreshAccount = { accountState.run { account = accountState.api.get("/auth/me") } }
            LaunchedEffect(accountState) { refreshAccount() }
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            val pagers = remember(serverUrl, token) { List(2) {
                com.hemanager.mobile.data.media.MediaPagingController(scope,
                    com.hemanager.mobile.data.media.ServerMediaPageLoader(serverUrl, token))
            } }
            androidx.compose.runtime.DisposableEffect(pagers) { onDispose { pagers.forEach { it.close() } } }
            val deletions = remember(serverUrl, token) {
                com.hemanager.mobile.feature.library.LibraryDeletionCoordinator(
                    scope = scope,
                    delete = { id -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        ApiClient(serverUrl, token).deleteMedia(id)
                    } },
                    onDeleted = { id -> pagers.forEach { pager ->
                        if (pager.state.value.items.any { it.id == id }) pager.removeItem(id)
                    } },
                    onUnauthorized = { error ->
                        if (error is ApiClient.UnauthorizedException) { logout(); true } else false
                    },
                )
            }
            androidx.compose.runtime.DisposableEffect(deletions) { onDispose { deletions.close() } }
            var work by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
            val browse = tab == 0 || tab == 2
            val route = if (tab == 1) discoverRoute else moreRoute
            androidx.activity.compose.BackHandler(tab != 0 || work != 0) {
                when {
                    browse && work != 0 -> work = 0
                    !browse && route.isNotEmpty() -> if (tab == 1) discoverRoute = "" else moreRoute = ""
                    else -> tab = 0
                }
            }
            AdaptiveAppNavigation(tab = tab, onSelect = { next ->
                dismissInput()
                if (next != tab) work = 0
                tab = next
            }, showBottomBar = if (browse) work == 0 else route.isEmpty(), snackbarHost = {
                androidx.compose.material3.SnackbarHost(deletions.snackbarHostState, Modifier.navigationBarsPadding())
            }) {
                saved.SaveableStateProvider(tab) {
                    if (browse) {
                        val favorites = tab == 2
                        val pager = pagers[if (favorites) 1 else 0]
                        val shelfState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                        if (work == 0) shelfState.SaveableStateProvider("shelf") { LibraryScreenV2(serverUrl, token,
                            onOpenCreators = { dismissInput(); moreRoute = "creators"; tab = 3 },
                            onOpenSettings = { dismissInput(); moreRoute = "settings"; tab = 3 },
                            onLogout = logout, favorites = favorites, pagingController = pager, deletionCoordinator = deletions,
                            onOpenDetail = { dismissInput(); work = it }, onChanged = { pagers[if (favorites) 0 else 1].refresh() }) }
                        if (work != 0) {
                            com.hemanager.mobile.feature.library.WorkDetail(serverUrl, token, work,
                                pager.state.value.items, onBack = { work = 0 }, onChanged = { fresh ->
                                    val previous = pagers.flatMap { it.state.value.items }.firstOrNull { it.id == fresh.id }
                                    pagers.forEach { it.updateItem(fresh) }
                                    if (previous != null && previous.favorite != fresh.favorite) pagers[1].refresh()
                                }, onLogout = logout)
                        }
                    } else {
                        ToolsScreen(serverUrl, token, discover = tab == 1, destination = route,
                            onOpen = { dismissInput(); if (tab == 1) discoverRoute = it else moreRoute = it },
                            account = account, accountError = accountState.error, retry = refreshAccount,
                            onLogout = logout, preferences = { back ->
                                SettingsScreen(serverUrl, serverHistory, onBack = back, onSwitchServer = { next ->
                                    prefs.serverUrl = next; prefs.clearToken(); serverUrl = next; token = ""
                                }, onLogout = logout, themeMode = themeMode, onThemeModeChange = onThemeModeChange)
                            })
                    }
                }
            }
        }
    }
}
