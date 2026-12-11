package com.hemanager.mobile.feature.library

import androidx.compose.material3.SnackbarData
import com.hemanager.mobile.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class LibraryDeletionCoordinatorTest {
    @Test fun undoRestoresTheItemAndDuplicateQueueDoesNotDeleteIt() = runBlocking {
        val deleted = mutableListOf<Int>()
        val coordinator = LibraryDeletionCoordinator(this, { deleted += it }, {}, { false })
        coordinator.queue(item(1))
        coordinator.queue(item(1))
        val snackbar = awaitSnackbar(coordinator, "已从媒体库移除「item-1」")
        assertEquals(setOf(1), coordinator.pendingIds.keys.toSet())
        snackbar.performAction()
        awaitSettled(coordinator)
        assertTrue(deleted.isEmpty())
        coordinator.close()
    }

    @Test fun leavingTheCallingScreenDoesNotCancelTheHostDeletion() = runBlocking {
        val deleted = mutableListOf<Int>()
        val synced = mutableListOf<Int>()
        val coordinator = LibraryDeletionCoordinator(this, { deleted += it }, { synced += it }, { false })
        // A transient screen can disappear as soon as it hands off the action.
        val screen = CoroutineScope(coroutineContext + Job())
        try {
            screen.launch { coordinator.queue(item(2)) }.join()
            val snackbar = awaitSnackbar(coordinator, "已从媒体库移除「item-2」")
            screen.cancel()
            assertTrue(2 in coordinator.pendingIds)
            snackbar.dismiss()
            awaitSettled(coordinator)
            assertEquals(listOf(2), deleted)
            assertEquals(listOf(2), synced)
        } finally {
            screen.cancel()
            coordinator.close()
        }
    }

    @Test fun eachQueuedItemKeepsItsOwnUndoDecision() = runBlocking {
        val deleted = mutableListOf<Int>()
        val coordinator = LibraryDeletionCoordinator(this, { deleted += it }, {}, { false })
        coordinator.queue(item(1))
        coordinator.queue(item(2))
        awaitSnackbar(coordinator, "已从媒体库移除「item-1」").performAction()
        awaitSnackbar(coordinator, "已从媒体库移除「item-2」").dismiss()
        awaitSettled(coordinator)
        assertEquals(listOf(2), deleted)
        coordinator.close()
    }

    @Test fun networkFailureRestoresTheItemBeforeDisplayingTheError() = runBlocking {
        val coordinator = LibraryDeletionCoordinator(this,
            delete = { throw IOException("offline") }, onDeleted = { error("must not sync a failed delete") },
            onUnauthorized = { false })
        coordinator.queue(item(3))
        awaitSnackbar(coordinator, "已从媒体库移除「item-3」").dismiss()
        val error = awaitSnackbar(coordinator, "删除失败: offline")
        assertFalse(3 in coordinator.pendingIds)
        error.dismiss()
        coordinator.close()
    }

    @Test fun unauthorizedFailureRestoresTheItemAndUsesTheSessionHandler() = runBlocking {
        var unauthorized = false
        val coordinator = LibraryDeletionCoordinator(this,
            delete = { throw IOException("expired") }, onDeleted = {},
            onUnauthorized = { unauthorized = true; true })
        coordinator.queue(item(4))
        awaitSnackbar(coordinator, "已从媒体库移除「item-4」").dismiss()
        awaitSettled(coordinator)
        assertTrue(unauthorized)
        assertEquals(null, coordinator.snackbarHostState.currentSnackbarData)
        coordinator.close()
    }

    @Test fun cancelAndCloseClearPendingItemsWithoutCommittingThem() = runBlocking {
        val deleted = mutableListOf<Int>()
        val coordinator = LibraryDeletionCoordinator(this, { deleted += it }, {}, { false })
        coordinator.queue(item(1))
        awaitSnackbar(coordinator, "已从媒体库移除「item-1」")
        coordinator.cancel(1)
        awaitSettled(coordinator)
        coordinator.queue(item(2))
        coordinator.queue(item(3))
        coordinator.close()
        coordinator.queue(item(4))
        awaitSettled(coordinator)
        assertTrue(deleted.isEmpty())
    }

    @Test fun anAlreadyCancelledHostDoesNotCreateAnOrphanedPendingItem() = runBlocking {
        val host = CoroutineScope(coroutineContext + Job())
        host.cancel()
        val coordinator = LibraryDeletionCoordinator(host, { error("host is gone") }, {}, { false })
        coordinator.queue(item(1))
        assertTrue(coordinator.pendingIds.isEmpty())
        coordinator.close()
    }

    private suspend fun awaitSnackbar(coordinator: LibraryDeletionCoordinator, message: String): SnackbarData =
        withTimeout(2_000) {
            while (coordinator.snackbarHostState.currentSnackbarData?.visuals?.message != message) delay(1)
            coordinator.snackbarHostState.currentSnackbarData!!
        }

    private suspend fun awaitSettled(coordinator: LibraryDeletionCoordinator) = withTimeout(2_000) {
        while (coordinator.pendingIds.isNotEmpty()) delay(1)
        // Let the completed/cancelled job finish its completion handler, too.
        delay(1)
    }

    private fun item(id: Int) = MediaItem(id = id, title = "item-$id")
}
