package com.hemanager.mobile.data.media

import android.content.Intent
import androidx.annotation.WorkerThread
import androidx.core.content.IntentCompat
import kotlinx.coroutines.runBlocking
import java.util.concurrent.ConcurrentHashMap

/** Absolute photo positions for the image library, or a fixed list for other entry points. */
internal class PhotoPlaylist(
    private val query: MediaQuery?,
    val total: Int,
    private val offset: Int,
    private val initialIds: IntArray,
    private val loader: MediaPageLoader,
) {
    private val pages = ConcurrentHashMap<Int, IntArray>().apply { put(offset, initialIds) }

    fun startIndex(id: Int) = offset + initialIds.indexOf(id).coerceAtLeast(0)

    fun cachedId(index: Int): Int? {
        if (query == null) return initialIds.getOrNull(index)
        val start = index - index % DEFAULT_MEDIA_PAGE_SIZE
        return pages[start]?.getOrNull(index - start)
    }

    // Prefetch and display may need the same batch. Serialize misses only, keeping
    // cached lookups (including the UI's height lookup) independent of network I/O.
    @WorkerThread
    fun idAt(index: Int): Int {
        require(index in 0 until total)
        cachedId(index)?.let { return it }
        val start = index - index % DEFAULT_MEDIA_PAGE_SIZE
        return synchronized(pages) {
            cachedId(index)?.let { return it }
            val page = runBlocking { loader.load(checkNotNull(query), DEFAULT_MEDIA_PAGE_SIZE, start) }
            val ids = page.items.map { it.id }.toIntArray()
            val id = ids[index - start]
            pages[start] = ids
            id
        }
    }

    companion object {
        private const val QUERY = "photo_query"
        private const val TOTAL = "photo_total"
        private const val OFFSET = "photo_offset"

        fun attach(intent: Intent, state: MediaPagingState) {
            // A mixed library's total includes non-images and cannot index a photo playlist.
            if (state.query.mediaType != "image") return
            val total = state.totalCount ?: return
            intent.putExtra(QUERY, state.query)
            intent.putExtra(TOTAL, total)
            intent.putExtra(OFFSET, state.pageIndex * DEFAULT_MEDIA_PAGE_SIZE)
        }

        @JvmStatic
        fun fromIntent(intent: Intent, id: Int, server: String, token: String): PhotoPlaylist {
            val ids = intent.getIntArrayExtra("playlist_ids")?.takeIf { id in it } ?: intArrayOf(id)
            val query = IntentCompat.getSerializableExtra(intent, QUERY, MediaQuery::class.java)
            val offset = intent.getIntExtra(OFFSET, 0)
            val total = intent.getIntExtra(TOTAL, 0)
            val loader = ServerMediaPageLoader(server, token)
            return if (query != null && total >= offset + ids.size) {
                PhotoPlaylist(query, total, offset, ids, loader)
            } else {
                PhotoPlaylist(null, ids.size, 0, ids, loader)
            }
        }
    }
}
