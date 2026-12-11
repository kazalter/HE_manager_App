package com.hemanager.mobile.feature.tools

import java.util.ArrayDeque
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeActionsTest {
    @Test
    fun rapidActionsSubmitOnlyOnceBeforeCoroutineStarts() {
        val dispatcher = QueuedDispatcher()
        val scope = CoroutineScope(Job() + dispatcher)
        val actions = NativeActions(NativeApi("https://example.invalid", "test"), scope) {}
        var submissions = 0

        actions.run(lockBack = true) { submissions++ }
        actions.run { submissions++ }

        assertTrue(actions.busy)
        assertTrue(actions.backLocked)
        dispatcher.runPending()
        assertEquals(1, submissions)
        assertFalse(actions.busy)
        assertFalse(actions.backLocked)
        scope.cancel()
    }

    @Test
    fun cancelledScopeDoesNotLockActionsOrBackNavigation() {
        val dispatcher = QueuedDispatcher()
        val scope = CoroutineScope(Job() + dispatcher)
        val actions = NativeActions(NativeApi("https://example.invalid", "test"), scope) {}
        scope.cancel()

        actions.run(lockBack = true) { error("Cancelled action must not run") }

        assertFalse(actions.busy)
        assertFalse(actions.backLocked)
        dispatcher.runPending()
        assertFalse(actions.busy)
    }

    @Test
    fun cancellationBeforeQueuedActionStartsReleasesLocks() {
        val dispatcher = QueuedDispatcher()
        val scope = CoroutineScope(Job() + dispatcher)
        val actions = NativeActions(NativeApi("https://example.invalid", "test"), scope) {}

        actions.run(lockBack = true) { error("Cancelled action must not run") }
        scope.cancel()
        dispatcher.runPending()

        assertFalse(actions.busy)
        assertFalse(actions.backLocked)
    }

    private class QueuedDispatcher : CoroutineDispatcher() {
        private val pending = ArrayDeque<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            pending.addLast(block)
        }

        fun runPending() {
            while (pending.isNotEmpty()) pending.removeFirst().run()
        }
    }
}
