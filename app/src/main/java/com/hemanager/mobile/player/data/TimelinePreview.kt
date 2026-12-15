package com.hemanager.mobile.player.data

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

internal data class PreviewCue(
    val start: Long, val end: Long, val sheet: String,
    val x: Int, val y: Int, val width: Int, val height: Int,
)

private val cover = Regex("""[A-Za-z0-9_-][A-Za-z0-9_.-]*\.jpg""")
private val time = """(\d{2,4}):([0-5]\d):([0-5]\d)\.(\d{3})"""
private val cue = Regex("""$time --> $time\n([A-Za-z0-9_.-]+_\d+\.jpg)#xywh=(\d{1,5}),(\d{1,5}),(\d{1,4}),(\d{1,4})""")

internal fun parsePreview(text: String, coverName: String): List<PreviewCue> {
    if (!cover.matches(coverName)) return emptyList()
    val prefix = coverName.removeSuffix(".jpg") + "_"
    return text.replace("\r", "").split("\n\n").mapNotNull { block ->
        val g = cue.matchEntire(block.trim())?.groupValues ?: return@mapNotNull null
        fun ms(i: Int) = ((g[i].toLong() * 60 + g[i+1].toLong()) * 60 + g[i+2].toLong()) * 1000 + g[i+3].toLong()
        val frame = PreviewCue(ms(1), ms(5), g[9], g[10].toInt(), g[11].toInt(), g[12].toInt(), g[13].toInt())
        frame.takeIf { it.sheet.startsWith(prefix) && it.end > it.start &&
            it.width in 1..1024 && it.height in 1..1024 }
    }.sortedBy { it.start }
}

internal fun List<PreviewCue>.atPosition(ms: Long): PreviewCue? {
    val i = binarySearchBy(ms) { it.start }
    val frame = getOrNull(if (i >= 0) i else -i - 2) ?: return null
    return frame.takeIf { ms < it.end || it === last() }
}

internal class TimelinePreview(private val server: String, private val token: String) {
    private companion object {
        val http = OkHttpClient.Builder().followRedirects(false).callTimeout(8, TimeUnit.SECONDS).build()
    }

    suspend fun index(name: String): List<PreviewCue> {
        if (!cover.matches(name)) return emptyList()
        val bytes = fetch(name.removeSuffix(".jpg") + ".vtt", 256 * 1024) ?: return emptyList()
        return parsePreview(bytes.decodeToString(), name)
    }

    suspend fun sheet(frame: PreviewCue) = fetch(frame.sheet, 5 * 1024 * 1024)

    private suspend fun fetch(file: String, limit: Int): ByteArray? = suspendCancellableCoroutine { cont ->
        val request = Request.Builder().url(server.trimEnd('/') + "/mobile/thumbnails/" + file)
            .header("Authorization", "Bearer $token").build()
        val call = http.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = cont.resume(null)
            override fun onResponse(call: Call, response: Response) {
                val bytes = try {
                    response.use {
                        if (!it.isSuccessful) null
                        else it.peekBody(limit + 1L).bytes().takeIf { data -> data.size in 1..limit }
                    }
                } catch (_: IOException) { null }
                cont.resume(bytes)
            }
        })
    }
}
