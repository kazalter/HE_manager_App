package com.hemanager.mobile

import android.os.SystemClock
import kotlinx.coroutines.*
import org.json.JSONObject
import java.util.UUID
import kotlin.math.roundToLong

internal data class ViewingRules(
    val videoSeconds: Int, val videoPercent: Int, val mangaSeconds: Int,
    val mangaPages: Int, val idleSeconds: Int, val mergeMinutes: Int
) {
    constructor(json: JSONObject) : this(
        json.getInt("video_seconds"), json.getInt("video_percent"), json.getInt("manga_seconds"),
        json.getInt("manga_pages"), json.getInt("idle_seconds"), json.getInt("merge_minutes")
    )
}

internal data class ViewingReport(val visit: String, val ms: Long, val pages: Int, val duration: Double, val completed: Boolean) {
    fun json() = JSONObject().put("visit", visit).put("active_ms", ms).put("pages", pages)
        .put("duration", duration).put("completed", completed)
}

// One visit per foreground player/reader. Cumulative snapshots make retries idempotent.
// The server alone merges visits across devices, by authenticated user and media.
internal class ViewingMeter(private val manga: Boolean, private val send: (ViewingReport) -> Unit) {
    var rules: ViewingRules? = null
    private var visit = UUID.randomUUID().toString()
    private var active = 0.0
    private var sent = 0L
    private var retryAfter = 0L
    private var previousTick = -1L
    private var position = -1L
    private var duration = 0L
    private var lastActive = -1L
    private var interaction = -1L
    private var visible = -1
    private val seen = mutableSetOf<Int>()
    private var count = 0
    private var completed = false

    fun interact(now: Long) { interaction = now }

    fun interrupt() {
        previousTick = -1
        position = -1
        flush(true)
    }

    fun failed(report: ViewingReport, now: Long) {
        if (visit == report.visit && sent == report.ms) {
            sent = 0
            retryAfter = now + 5000
        }
    }

    fun sampleVideo(now: Long, pos: Long, length: Long, rate: Float) {
        val elapsed = now - previousTick
        val played = (pos - position) / rate.toDouble()
        duration = length.coerceAtLeast(0)
        if (position >= 0 && elapsed in 1..2000 && played > 0 && played <= elapsed + 180) {
            val end = duration * 0.95
            add(now, minOf(played, elapsed.toDouble()), position < end && pos >= end)
        }
        previousTick = now
        position = pos
    }

    fun samplePage(now: Long, page: Int, total: Int) {
        val elapsed = now - previousTick
        if (page != visible && page >= 0) interact(now)
        if (page in 0 until total && visible >= 0 && elapsed in 1..2000 &&
            now - interaction <= (rules?.idleSeconds ?: 180) * 1000L) {
            count = total
            add(now, elapsed.toDouble(), page == total - 1, page)
        }
        visible = page
        previousTick = now
    }

    private fun add(now: Long, credit: Double, end: Boolean, page: Int = -1) {
        if (lastActive >= 0 && now - lastActive > (rules?.mergeMinutes ?: 30) * 60000L) {
            flush(true)
            visit = UUID.randomUUID().toString()
            active = 0.0
            sent = 0
            retryAfter = 0
            seen.clear()
            completed = false
        }
        lastActive = now
        if (page >= 0) seen.add(page)
        active += credit
        val justFinished = end && !completed
        completed = completed || end
        flush(justFinished)
    }

    fun flush(force: Boolean) {
        val policy = rules ?: return
        val ms = active.toLong()
        if (ms <= sent || (!force && (lastActive < retryAfter || sent > 0 && ms - sent < 15000))) return
        if (manga) {
            if (ms < policy.mangaSeconds * 1000L || seen.size < minOf(count, policy.mangaPages)) return
        } else {
            val percentMs = if (duration > 0) (duration * policy.videoPercent / 100.0).roundToLong() else Long.MAX_VALUE
            if (ms < minOf(percentMs, policy.videoSeconds * 1000L)) return
        }
        sent = ms
        send(ViewingReport(visit, ms, seen.size, duration / 1000.0, completed))
    }
}

class ViewingTracker(private val api: ApiClient, id: Int, manga: Boolean) {
    private val path = "/stats/viewing/" + id
    private val meter = ViewingMeter(manga, ::submit)
    private var retryAt = 0L
    private var loading = false

    // Bound the lifetime to actual requests so a final report survives Activity teardown.
    private val requests = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private fun ensureRules() {
        if (meter.rules != null || loading || SystemClock.elapsedRealtime() < retryAt) return
        loading = true
        requests.launch {
            try {
                meter.rules = withContext(Dispatchers.IO) { ViewingRules(api.getJsonObject(path).getJSONObject("rules")) }
                meter.flush(false)
            } catch (_: Exception) {
                retryAt = SystemClock.elapsedRealtime() + 15000
            } finally { loading = false }
        }
    }

    private fun submit(report: ViewingReport) {
        requests.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { api.postJson(path, report.json(), true).getBoolean("accepted") }.getOrDefault(false)
            }
            if (!ok) meter.failed(report, SystemClock.elapsedRealtime())
        }
    }

    fun video(pos: Long, duration: Long, speed: Float) {
        ensureRules()
        meter.sampleVideo(SystemClock.elapsedRealtime(), pos, duration, speed)
    }
    fun page(index: Int, total: Int) {
        ensureRules()
        meter.samplePage(SystemClock.elapsedRealtime(), index, total)
    }
    fun interact() = meter.interact(SystemClock.elapsedRealtime())
    fun interrupt() = meter.interrupt()
}
