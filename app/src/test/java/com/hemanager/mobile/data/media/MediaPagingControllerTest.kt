package com.hemanager.mobile.data.media

import com.hemanager.mobile.MediaItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class MediaPagingControllerTest {
    @Test
    fun firstNextAndLastPageUseLoadedItemCountAsOffset() = runBlocking {
        val offsets = mutableListOf<Int>()
        val loader = MediaPageLoader { _, _, offset ->
            offsets += offset
            val ids = when (offset) {
                0 -> 1..3
                3 -> 4..5
                else -> IntRange.EMPTY
            }
            MediaPage(ids.map(::item), totalCount = 5, offset = offset)
        }
        val controller = MediaPagingController(this, loader, pageSize = 3)

        controller.submitQuery(MediaQuery())
        awaitIdle(controller)
        controller.append()
        awaitIdle(controller)

        assertEquals(listOf(0, 3), offsets)
        assertEquals(listOf(1, 2, 3, 4, 5), controller.state.value.items.map { it.id })
        assertEquals(5, controller.state.value.totalCount)
        assertTrue(controller.state.value.endReached)
        controller.close()
    }

    @Test
    fun queryChangeClearsPagesAndCancelsOldRequest() = runBlocking {
        val oldStarted = CompletableDeferred<Unit>()
        val oldCancelled = CompletableDeferred<Unit>()
        val loader = MediaPageLoader { query, _, offset ->
            if (query.search == "old") {
                oldStarted.complete(Unit)
                try {
                    delay(5_000)
                } finally {
                    oldCancelled.complete(Unit)
                }
            }
            MediaPage(listOf(item(if (query.mediaType == "manga") 9 else 8)), 1, offset)
        }
        val controller = MediaPagingController(this, loader, pageSize = 3)

        controller.submitQuery(MediaQuery(search = "old"))
        oldStarted.await()
        controller.submitQuery(MediaQuery(mediaType = "manga", search = "new", sort = "title"))
        oldCancelled.await()
        awaitIdle(controller)

        assertEquals(listOf(9), controller.state.value.items.map { it.id })
        assertEquals(MediaQuery("manga", "new", "title"), controller.state.value.query)
        controller.close()
    }

    @Test
    fun appendFailureKeepsItemsAndRetryContinues() = runBlocking {
        var failAppend = true
        val loader = MediaPageLoader { _, _, offset ->
            if (offset == 2 && failAppend) throw IOException("offline")
            val ids = if (offset == 0) listOf(1, 2) else listOf(3)
            MediaPage(ids.map(::item), 3, offset)
        }
        val controller = MediaPagingController(this, loader, pageSize = 2)

        controller.submitQuery(MediaQuery())
        awaitIdle(controller)
        controller.append()
        awaitIdle(controller)
        assertEquals(listOf(1, 2), controller.state.value.items.map { it.id })
        assertTrue(controller.state.value.error is IOException)

        failAppend = false
        controller.retry()
        awaitIdle(controller)
        assertEquals(listOf(1, 2, 3), controller.state.value.items.map { it.id })
        assertNull(controller.state.value.error)
        controller.close()
    }

    @Test
    fun duplicateItemsAcrossPagesAreRemoved() = runBlocking {
        val loader = MediaPageLoader { _, _, offset ->
            val ids = if (offset == 0) listOf(1, 2) else listOf(2, 3)
            MediaPage(ids.map(::item), 3, offset)
        }
        val controller = MediaPagingController(this, loader, pageSize = 2)

        controller.submitQuery(MediaQuery())
        awaitIdle(controller)
        controller.append()
        awaitIdle(controller)

        assertEquals(listOf(1, 2, 3), controller.state.value.items.map { it.id })
        controller.close()
    }

    @Test
    fun emptyPageAndTotalCountHeaderHelpersAreHandled() = runBlocking {
        val loader = MediaPageLoader { _, _, offset -> MediaPage(emptyList(), 0, offset) }
        val controller = MediaPagingController(this, loader, pageSize = 48)

        controller.submitQuery(MediaQuery())
        awaitIdle(controller)

        assertTrue(controller.state.value.items.isEmpty())
        assertTrue(controller.state.value.endReached)
        assertEquals(2208, ServerMediaPageLoader.parseTotalCount("2208"))
        assertNull(ServerMediaPageLoader.parseTotalCount(null))
        assertEquals(
            "/mobile/media?limit=48&offset=0&media_type=manga&search=%E7%8C%AB%20girl&sort=title",
            ServerMediaPageLoader.buildMediaPath(
                MediaQuery(mediaType = "manga", search = "猫 girl", sort = "title"),
                limit = 48,
                offset = 0,
            )
        )
        controller.close()
    }

    @Test
    fun favoritesAndFiltersRequestServerSidePagination() {
        assertEquals("/media?limit=24&offset=48&favorite=true&view_status=viewing&source_site=local&is_missing=false&sort=date",
            ServerMediaPageLoader.buildMediaPath(MediaQuery(favorites = true, status = "viewing", source = "local"), 24, 48))
    }

    @Test
    fun legacyBodyWithoutTotalHeaderStillAppendsUntilShortPage() = runBlocking {
        val loader = MediaPageLoader { _, _, offset ->
            val ids = if (offset == 0) listOf(1, 2) else listOf(3)
            MediaPage(ids.map(::item), totalCount = null, offset = offset)
        }
        val controller = MediaPagingController(this, loader, pageSize = 2)

        controller.submitQuery(MediaQuery())
        awaitIdle(controller)
        assertFalse(controller.state.value.endReached)
        controller.append()
        awaitIdle(controller)

        assertEquals(listOf(1, 2, 3), controller.state.value.items.map { it.id })
        assertTrue(controller.state.value.endReached)
        controller.close()
    }

    @Test
    fun unauthorizedRefreshIsExposedWithoutDiscardingCurrentItems() = runBlocking {
        var unauthorized = false
        val loader = MediaPageLoader { _, _, offset ->
            if (unauthorized) throw com.hemanager.mobile.ApiClient.UnauthorizedException("expired")
            MediaPage(listOf(item(1)), 1, offset)
        }
        val controller = MediaPagingController(this, loader, pageSize = 2)

        controller.submitQuery(MediaQuery())
        awaitIdle(controller)
        unauthorized = true
        controller.refresh()
        awaitIdle(controller)

        assertEquals(listOf(1), controller.state.value.items.map { it.id })
        assertTrue(controller.state.value.error is com.hemanager.mobile.ApiClient.UnauthorizedException)
        assertFalse(controller.state.value.refreshing)
        controller.close()
    }

    private suspend fun awaitIdle(controller: MediaPagingController) {
        repeat(200) {
            val state = controller.state.value
            if (!state.refreshing && !state.appending) return
            delay(5)
        }
        error("pager did not become idle")
    }

    private fun item(id: Int) = MediaItem(id = id, title = "item-$id")
}
