package com.hemanager.mobile.feature.tools

import android.webkit.WebResourceResponse
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLDecoder

@Composable
internal fun Bd2WebGallery(server: String, token: String, back: () -> Unit) {
    val assets = LocalContext.current.assets
    val resources = remember(server, token, assets) {
        Bd2Resources(server, token) { assets.open("bd2-embed.html").bufferedReader().use { it.readText() } }
    }
    WebStage("BD2 动态", resources, "无法载入 BD2 动态，请检查 HE Manager 网页和素材服务。", back)
}

/** Load the deployed Vue gallery. Only native requests to the configured API carry credentials. */
internal class Bd2Resources(server: String, private val token: String, private val head: () -> String) : StageResources {
    private val api = server.toHttpUrl()
    private val root = api.newBuilder().port(if (api.port == 8010) 8011 else api.port)
        .encodedPath("/").query(null).fragment(null).build()
    override val renderer = root.newBuilder().fragment("/bd2-spine?embed=true").build()

    internal fun publicAsset(url: HttpUrl): Boolean {
        if (url.host != root.host || url.scheme != root.scheme || url.port != root.port) return false
        val path = url.encodedPath
        return path.startsWith("/assets/") || path.startsWith("/app-icons/") ||
            path == "/theme-init.js" || path == "/version.json" || path == "/manifest.webmanifest" || path == "/favicon.svg" || path == "/icons.svg"
    }

    internal fun acceptsApi(url: HttpUrl, method: String): Boolean {
        if (url.host != root.host || url.scheme != root.scheme || (url.port != root.port && url.port != api.port)) return false
        val path = url.encodedPath
        if (method == "POST") return path == "/bd2/spine/download" || path == "/bd2/spine/download/cancel" ||
            path == "/bd2/spine/download/viewer"
        return method == "GET" && (path == "/auth/status" || path == "/auth/me" ||
            path == "/bd2/spine" || path.startsWith("/bd2/spine/"))
    }

    override fun intercept(url: HttpUrl, method: String, headers: Map<String, String>): WebResourceResponse? {
        val path = url.encodedPath
        if (url.host == root.host && url.scheme == root.scheme && url.port == root.port && method == "GET") {
            if (path == "/") return document()
            if (publicAsset(url)) return null
        }
        if (!acceptsApi(url, method)) return LiveResources.blocked()
        val target = api.newBuilder().encodedPath(path).encodedQuery(url.encodedQuery).fragment(null).build()
        val request = Request.Builder().url(target).header("Authorization", "Bearer $token")
        if (method == "POST") {
            // WebResourceRequest does not expose POST bodies. The page mirrors the JSON in a local header.
            val encoded = headers.entries.find { it.key.equals("X-He-Body", true) }?.value
                ?: return LiveResources.blocked()
            if (encoded.length > 16384) return LiveResources.blocked()
            val json = try { URLDecoder.decode(encoded, "UTF-8") } catch (_: IllegalArgumentException) { return LiveResources.blocked() }
            request.post(json.toRequestBody("application/json".toMediaType()))
        }
        val response = client.newCall(request.build()).execute()
        if (response.isRedirect || response.code == 401 || response.body == null) {
            response.close()
            throw IOException("HTTP ${response.code}")
        }
        val body = response.body!!
        val mime = body.contentType()?.toString()?.substringBefore(';') ?: "application/octet-stream"
        return WebResourceResponse(mime, null, response.code, if (response.isSuccessful) "OK" else "Error",
            mapOf("Access-Control-Allow-Origin" to root.toString().trimEnd('/'), "Cache-Control" to "no-store"),
            body.byteStream())
    }

    private fun document(): WebResourceResponse {
        val html = client.newCall(Request.Builder().url(root).build()).execute().use { response ->
            if (!response.isSuccessful || response.body?.contentType()?.subtype != "html") throw IOException()
            response.body?.string() ?: throw IOException()
        }
        val at = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(html)?.let { it.range.last + 1 } ?: 0
        val page = html.substring(0, at) + head() + html.substring(at)
        return WebResourceResponse("text/html", "utf-8", page.byteInputStream())
    }

    companion object {
        private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
    }
}
