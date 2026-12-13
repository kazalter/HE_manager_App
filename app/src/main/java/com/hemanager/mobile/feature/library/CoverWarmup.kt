package com.hemanager.mobile.feature.library

import android.content.Context
import coil.ImageLoader
import com.hemanager.mobile.MediaItem
import com.hemanager.mobile.data.image.coverImageRequest
import com.hemanager.mobile.data.image.isCoverInMemory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Bound speculative decodes independently of the number of columns. Caller owns cancellation. */
internal suspend fun warmCovers(
    context: Context, loader: ImageLoader, server: String, token: String,
    items: List<MediaItem>, positions: Iterable<Int>, width: Int, height: Int,
    onLoaded: (() -> Unit)? = null
) = withContext(Dispatchers.IO) {
    val seen = HashSet<String>()
    val missing = positions.mapNotNull { index ->
        val item = items.getOrNull(index) ?: return@mapNotNull null
        val url = coverUrl(server, item) ?: return@mapNotNull null
        url.takeIf { seen.add(it) && !loader.isCoverInMemory(it, width, height) }
    }
    missing.chunked(3).forEach { batch ->
        ensureActive()
        coroutineScope {
            for (url in batch) launch {
                loader.execute(coverImageRequest(context, url, width, height, crossfadeMillis = 0, authToken = token))
                onLoaded?.invoke()
            }
        }
    }
}
