package com.hemanager.mobile.feature.tools

import android.webkit.WebResourceResponse
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

@Composable
internal fun LiveGallery(server: String, token: String, onBack: () -> Unit) {
    val resources = remember(server, token) { LiveResources(NativeApi(server, token)) }
    WebStage("碧蓝航线", resources, "无法打开碧蓝航线，请检查网页服务和皮肤清单。", onBack)
}

// Only the model proxy talks to the authenticated API. The HTML renderer never receives a token.
internal class LiveResources(private val api: NativeApi) : StageResources {
    private val base = api.origin.toHttpUrl()
    override val renderer = base.newBuilder().port(if (base.port == 8010) 8011 else base.port)
        .encodedPath("/l2d/").query(null).fragment(null).build()

    fun allows(url: HttpUrl) = url.scheme == renderer.scheme && url.host == renderer.host &&
        url.port == renderer.port && url.encodedPath.startsWith("/l2d/")

    private fun document(): WebResourceResponse {
        val html = client.newCall(Request.Builder().url(renderer).build()).execute().use { response ->
            if (!response.isSuccessful || response.body?.contentType()?.subtype != "html") throw IOException()
            response.body?.string() ?: throw IOException()
        }
        // The web viewer checks for a session before fetching its manifest. Expose a
        // per-document marker only. All model requests are authenticated in Kotlin.
        val bridge = """
            <style>
              html, body, #app, .layout, .stage, .canvas-host {
                width:100%!important; height:100vh!important; margin:0!important;
              }
              #app { position:fixed; inset:0; overflow:hidden }
              .layout.immersive .side-tabs, .layout.immersive .trigger-tabs { display:block!important }
              .fullscreen-hint { display:none!important }
            </style>
            <script>
              // The app owns the full-screen exit. Avoid nesting a second fullscreen session.
              new MutationObserver(() => {
                document.querySelectorAll('.stage-toolbar button').forEach(button => {
                  if (button.textContent.trim() === '全屏') button.hidden = document.documentElement.classList.contains('he-full');
                });
              }).observe(document.documentElement, { attributes:true, attributeFilter:['class'] });
              const readStorage = Storage.prototype.getItem;
              Storage.prototype.getItem = function(key) {
                return key === "he_manager_token" ? "native-session" : readStorage.call(this, key);
              };
            </script>
        """.trimIndent()
        val head = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(html)
        val at = head?.let { it.range.last + 1 } ?: 0
        val page = html.substring(0, at) + bridge + html.substring(at)
        return WebResourceResponse("text/html", "utf-8", page.byteInputStream())
    }

    override fun intercept(url: HttpUrl, method: String, headers: Map<String, String>): WebResourceResponse? {
        val session = url.encodedPath == "/l2d/models/session" && method == "POST"
        if (!allows(url) || (method != "GET" && !session)) return blocked()
        if (url.encodedPath == renderer.encodedPath) return document()
        if (!url.encodedPath.startsWith("/l2d/models/")) return null
        val target = base.newBuilder().encodedPath(url.encodedPath).encodedQuery(url.encodedQuery).fragment(null).build()
        val request = Request.Builder().url(target).header("Authorization", "Bearer ${api.token}")
            .apply { if (session) post(ByteArray(0).toRequestBody()) }.build()
        val response = client.newCall(request).execute()
        val body = response.body
        // Legacy deployments authenticate individual model GETs without a session endpoint.
        if (session && (response.isSuccessful || response.code in listOf(404, 405))) {
            response.close()
            return WebResourceResponse("application/json", "utf-8", "{}".byteInputStream())
        }
        if (response.code == 404 && !url.encodedPath.endsWith(".model3.json")) {
            response.close()
            return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), null)
        }
        if (!response.isSuccessful || body == null) {
            response.close()
            throw IOException("HTTP ${response.code}")
        }
        return WebResourceResponse(body.contentType()?.toString()?.substringBefore(';') ?: "application/octet-stream",
            null, body.byteStream())
    }

    companion object {
        private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
        fun blocked() = WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), null)
    }
}
