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
    @Test fun imageWallStartsAtTopAndKeepsAppendedPhotosOnRefresh() = runBlocking {
        val offsets = mutableListOf<Int>()
        val controller = MediaPagingController(this, MediaPageLoader { _, size, offset ->
            offsets += offset
            MediaPage((offset until minOf(offset + size, 103)).map(::item), 103, offset)
        })
        val images = MediaQuery(mediaType = "image", favorites = true)
        controller.submitQuery(images, initialPage = 2)
        awaitIdle(controller)
        controller.append()
        controller.append()
        awaitIdle(controller)
        assertEquals(96, controller.state.value.items.size)
        controller.refresh()
        awaitIdle(controller)
        assertEquals((0..95).toList(), controller.state.value.items.map { it.id })
        controller.append()
        awaitIdle(controller)
        assertTrue(controller.state.value.endReached)
        controller.append()
        assertEquals(listOf(0, 48, 0, 48, 96), offsets)
        assertEquals(103, controller.state.value.items.size)
        controller.submitQuery(images.copy(search = "new"))
        awaitIdle(controller)
        assertEquals(48, controller.state.value.items.size)
        controller.close()
    }

    @Test
    fun resumeRefreshPreservesTwoPagesAndPublishesThemTogether() = runBlocking {
        var restoring = false
        val secondPageStarted = CompletableDeferred<Unit>()
        val releaseSecondPage = CompletableDeferred<Unit>()
        val requests = mutableListOf<Pair<Int, Int>>()
        val loader = MediaPageLoader { _, limit, offset ->
            requests += limit to offset
            if (restoring && offset == 3) {
                secondPageStarted.complete(Unit)
                releaseSecondPage.await()
            }
            MediaPage((offset + 1..offset + 3).map { item(it).copy(title = if (restoring) "updated-$it" else "item-$it") }, 9, offset)
        }
        val controller = MediaPagingController(this, loader, pageSize = 3)
        controller.submitQuery(MediaQuery())
        awaitIdle(controller)
        controller.append()
        awaitIdle(controller)
        val original = controller.state.value.items

        restoring = true
        controller.refreshLoadedPages()
        secondPageStarted.await()
        assertTrue(controller.state.value.refreshing)
        assertEquals(original, controller.state.value.items)
        releaseSecondPage.complete(Unit)
        awaitIdle(controller)

        assertEquals((1..6).toList(), controller.state.value.items.map { it.id })
        assertTrue(controller.state.value.items.all { it.title.startsWith("updated-") })
        assertEquals(listOf(3 to 0, 3 to 3, 3 to 0, 3 to 3), requests)
        assertFalse(controller.state.value.endReached)
        controller.close()
    }

    @Test
    fun resumeRefreshFailureOnSecondPageKeepsTheEntireSnapshotAndRetriesAllPages() = runBlocking {
        var restoring = false
        var failSecond = true
        val loader = MediaPageLoader { _, _, offset ->
            if (restoring && offset == 3 && failSecond) throw IOException("second page offline")
            MediaPage((offset + 1..offset + 3).map { item(it).copy(title = if (restoring) "updated-$it" else "item-$it") }, 9, offset)
        }
        val controller = MediaPagingController(this, loader, pageSize = 3)
        controller.submitQuery(MediaQuery())
        awaitIdle(controller)
        controller.append()
        awaitIdle(controller)
        val original = controller.state.value

        restoring = true
        controller.refreshLoadedPages()
        awaitIdle(controller)
        assertEquals(original.items, controller.state.value.items)
        assertEquals(original.totalCount, controller.state.value.totalCount)
        assertTrue(controller.state.value.error is IOException)

        failSecond = false
        controller.retry()
        awaitIdle(controller)
        assertEquals(6, controller.state.value.items.size)
        assertTrue(controller.state.value.items.all { it.title.startsWith("updated-") })
        assertNull(controller.state.value.error)
        controller.close()
    }

    @Test
    fun switchingQueryCancelsAnInFlightMultiPageResumeRefresh() = runBlocking {
        var restoring = false
        val secondPageStarted = CompletableDeferred<Unit>()
        val secondPageCancelled = CompletableDeferred<Unit>()
        val loader = MediaPageLoader { query, _, offset ->
            if (query.search == "new") return@MediaPageLoader MediaPage(listOf(item(99)), 1, offset)
            if (restoring && offset == 3) {
                secondPageStarted.complete(Unit)
                try { delay(5_000) } finally { secondPageCancelled.complete(Unit) }
            }
            MediaPage((offset + 1..offset + 3).map(::item), 9, offset)
        }
        val controller = MediaPagingController(this, loader, pageSize = 3)
        controller.submitQuery(MediaQuery(search = "old"))
        awaitIdle(controller)
        controller.append()
        awaitIdle(controller)
        restoring = true
        controller.refreshLoadedPages()
        secondPageStarted.await()

        controller.submitQuery(MediaQuery(search = "new"))
        secondPageCancelled.await()
        awaitIdle(controller)
        assertEquals("new", controller.state.value.query.search)
        assertEquals(listOf(99), controller.state.value.items.map { it.id })
        assertNull(controller.state.value.error)
        controller.close()
    }

    @Test
    fun resumeRefreshStopsWhenTheServerLibraryHasBecomeShorter() = runBlocking {
        var shorter = false
        val offsets = mutableListOf<Int>()
        val loader = MediaPageLoader { _, _, offset ->
            offsets += offset
            if (shorter) MediaPage(listOf(item(1), item(2)), 2, offset)
            else MediaPage((offset + 1..offset + 3).map(::item), 9, offset)
        }
        val controller = MediaPagingController(this, loader, pageSize = 3)
        controller.submitQuery(MediaQuery())
        awaitIdle(controller)
        controller.append()
        awaitIdle(controller)
        offsets.clear()
        shorter = true
        controller.refreshLoadedPages()
        awaitIdle(controller)
        assertEquals(listOf(0), offsets)
        assertEquals(listOf(1, 2), controller.state.value.items.map { it.id })
        assertEquals(2, controller.state.value.totalCount)
        assertTrue(controller.state.value.endReached)
        controller.close()
    }

    @Test
    fun resumeRefreshAndAppendAdvanceRawOffsetsWhenPagesContainDuplicateIds() = runBlocking {
        val offsets = mutableListOf<Int>()
        val loader = MediaPageLoader { _, _, offset ->
            offsets += offset
            val ids = when (offset) { 0 -> listOf(1, 2); 2 -> listOf(2, 3); else -> listOf(4, 5) }
            MediaPage(ids.map(::item), totalCount = null, offset = offset)
        }
        val controller = MediaPagingController(this, loader, pageSize = 2)
        controller.submitQuery(MediaQuery())
        awaitIdle(controller)
        controller.append()
        awaitIdle(controller)
        controller.refreshLoadedPages()
        awaitIdle(controller)
        controller.append()
        awaitIdle(controller)
        assertEquals(listOf(0, 2, 0, 2, 4), offsets)
        assertEquals(listOf(1, 2, 3, 4, 5), controller.state.value.items.map { it.id })
        controller.close()
    }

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

    @Test fun randomRoamingUsesTheSameSeedAcrossBothMediaEndpoints() {
        val query = MediaQuery(sort = "random", seed = 786123)
        assertEquals("/mobile/media?limit=48&offset=48&sort=random&seed=786123",
            ServerMediaPageLoader.buildMediaPath(query, 48, 48))
        assertEquals("/media?limit=48&offset=0&favorite=true&is_missing=false&sort=random&seed=786123",
            ServerMediaPageLoader.buildMediaPath(query.copy(favorites = true), 48, 0))
        assertEquals("/mobile/media?limit=48&offset=0&sort=date",
            ServerMediaPageLoader.buildMediaPath(query.copy(sort = "date"), 48, 0))
    }

    @Test fun roamingPersistsOnResumeAndReshufflingStartsAtPageOne() = runBlocking {
        val calls = mutableListOf<Pair<Int?, Int>>()
        val controller = MediaPagingController(this, MediaPageLoader { query, size, offset ->
            calls += query.seed to offset
            MediaPage((offset until offset + size).map(::item), 120, offset)
        })
        val query = MediaQuery(sort = "random", seed = 100001)
        controller.submitQuery(query)
        awaitIdle(controller)
        controller.goToPage(1)
        awaitIdle(controller)
        controller.refreshLoadedPages()
        awaitIdle(controller)
        controller.submitQuery(query)
        val next = nextRoamSeed(100001)
        assertTrue(next in 100000..999999 && next != 100001)
        controller.submitQuery(query.copy(seed = next))
        awaitIdle(controller)
        assertEquals(listOf(100001 to 0, 100001 to 48, 100001 to 48, next to 0), calls)
        assertEquals(0, controller.state.value.pageIndex)
        controller.close()
    }

    @Test fun directJumpRetriesAndClampsAfterDeletion() = runBlocking {
        var count = 10
        var fail = true
        val offsets = mutableListOf<Int>()
        val controller = MediaPagingController(this, MediaPageLoader { _, size, offset ->
            offsets += offset
            if (offset == 9 && fail) throw IOException()
            MediaPage((offset until minOf(offset + size, count)).map(::item), count, offset)
        }, pageSize = 3)
        controller.submitQuery(MediaQuery())
        awaitIdle(controller)
        controller.goToPage(3)
        awaitIdle(controller)
        assertEquals(0, controller.state.value.pageIndex)
        assertEquals(3, controller.state.value.items.size)
        fail = false
        controller.retry()
        awaitIdle(controller)
        assertEquals(listOf(9), controller.state.value.items.map { it.id })
        controller.refreshLoadedPages()
        awaitIdle(controller)
        assertEquals(3, controller.state.value.pageIndex)
        count = 9
        controller.refresh()
        awaitIdle(controller)
        assertEquals(2, controller.state.value.pageIndex)
        controller.submitQuery(MediaQuery(search = "new"))
        awaitIdle(controller)
        assertEquals(0, controller.state.value.pageIndex)
        assertEquals(listOf(0, 9, 9, 9, 9, 6, 0), offsets)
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
