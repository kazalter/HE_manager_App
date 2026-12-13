package com.hemanager.mobile.feature.tools

import android.annotation.SuppressLint
import android.view.View
import android.view.ViewGroup.LayoutParams
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.hemanager.mobile.ui.host.LocalStageFullscreen
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

internal interface StageResources {
    val renderer: HttpUrl
    fun intercept(url: HttpUrl, method: String, headers: Map<String, String>): WebResourceResponse?
}

// A missing optional theme, icon or model file must not tear down an interactive page.
internal fun requiredStageAsset(path: String): Boolean =
    path == "/auth/status" || path == "/auth/me" ||
        path == "/l2d/models/manifest.json" || path == "/l2d/models/session" ||
        path == "/l2d/libs/live2dcubismcore.min.js" ||
        (path.endsWith(".js") && (path.startsWith("/assets/") || path.startsWith("/l2d/assets/")))

private data class CustomPlayer(val view: View, val callback: WebChromeClient.CustomViewCallback)

/** Resize the existing stage instead of moving it into a dialog. This preserves WebGL
 * state, the selected model and the page's scroll position while both rails disappear. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun WebStage(title: String, source: StageResources, error: String, close: () -> Unit) {
    var retry by remember { mutableIntStateOf(0) }
    var wide by LocalStageFullscreen.current
    var custom by remember { mutableStateOf<CustomPlayer?>(null) }
    var page by remember { mutableStateOf<WebView?>(null) }
    fun exit() {
        val previous = custom
        custom = null
        wide = false
        previous?.callback?.onCustomViewHidden()
    }
    DisposableEffect(Unit) { onDispose { exit() } }
    BackHandler { if (wide) exit() else close() }
    LaunchedEffect(page, wide) {
        page?.evaluateJavascript("document.documentElement.classList.toggle('he-full', $wide)", null)
    }
    Column(Modifier.fillMaxSize().then(if (wide) Modifier.background(Color.Black) else Modifier.safeDrawingPadding())) {
        if (!wide) Row(Modifier.padding(start = 16.dp)) {
            CollectionHeading(title) {
                IconButton(onClick = { retry++ }) { Icon(Icons.Outlined.Refresh, "重新载入") }
                IconButton(onClick = { wide = true }) { Icon(Icons.Outlined.Fullscreen, "全屏") }
                IconButton(onClick = close) { Icon(Icons.Outlined.Close, "返回图鉴") }
            }
        }
        key(source, retry) {
            var failure by remember { mutableStateOf<String?>(null) }
            var loading by remember { mutableStateOf(true) }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (failure != null) {
                    ToolError("$error ${failure.orEmpty()}") { retry++ }
                } else {
                    AndroidView(modifier = Modifier.fillMaxSize(), factory = { context ->
                        WebView(context).apply {
                            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                            setBackgroundColor(android.graphics.Color.BLACK)
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webChromeClient = object : WebChromeClient() {
                                override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                                    if (custom != null) return callback.onCustomViewHidden()
                                    custom = CustomPlayer(view, callback)
                                    wide = true
                                }
                                override fun onHideCustomView() {
                                    custom = null
                                    wide = false
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, url: String) = true
                                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                                    val url = request.url.toString().toHttpUrlOrNull() ?: return LiveResources.blocked()
                                    return try {
                                        source.intercept(url, request.method, request.requestHeaders)
                                    } catch (_: IOException) {
                                        if (request.isForMainFrame || requiredStageAsset(url.encodedPath)) {
                                            view.post { failure = "网页或登录服务未响应" }
                                        }
                                        LiveResources.blocked()
                                    }
                                }
                                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                    if (request.isForMainFrame || requiredStageAsset(request.url.path.orEmpty())) failure = "网络错误 ${error.errorCode}"
                                }
                                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                                    if (request.isForMainFrame || requiredStageAsset(request.url.path.orEmpty())) failure = "HTTP ${response.statusCode}"
                                }
                                override fun onPageFinished(view: WebView, url: String) {
                                    if (failure != null) return
                                    loading = false
                                    page = view
                                }
                            }
                            loadUrl(source.renderer.toString())
                        }
                    }, onRelease = {
                        if (page === it) page = null
                        it.webViewClient = WebViewClient()
                        it.stopLoading()
                        it.webChromeClient = null
                        it.destroy()
                    })
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    custom?.let { player -> AndroidView(factory = { player.view }, modifier = Modifier.fillMaxSize()) }
                }
                if (wide) FilledTonalIconButton(onClick = ::exit, modifier = Modifier.align(Alignment.TopEnd)
                    .displayCutoutPadding().padding(10.dp)) {
                    Icon(Icons.Outlined.FullscreenExit, "退出全屏")
                }
            }
        }
    }
}
