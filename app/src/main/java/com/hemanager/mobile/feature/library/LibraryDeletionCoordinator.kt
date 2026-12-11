package com.hemanager.mobile.feature.library

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.mutableStateMapOf
import com.hemanager.mobile.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Own this with the signed-in host so its undo window survives tab/detail navigation. */
internal class LibraryDeletionCoordinator(
    private val scope: CoroutineScope,
    private val delete: suspend (Int) -> Unit,
    private val onDeleted: (Int) -> Unit,
    private val onUnauthorized: (Throwable) -> Boolean,
    private val errorText: (Throwable) -> String = { it.message ?: "操作失败，请重试" },
    val snackbarHostState: SnackbarHostState = SnackbarHostState(),
) {
    val pendingIds = mutableStateMapOf<Int, Unit>()
    private val jobs = mutableMapOf<Int, Job>()
    private var closed = false

    fun queue(item: MediaItem) {
        if (closed || !scope.isActive || item.id in jobs) return
        pendingIds[item.id] = Unit
        // Register before starting, including on an immediate test dispatcher. A
        // cancellation before the body starts must also clear the pending marker.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = snackbarHostState.showSnackbar(
                    message = "已从媒体库移除「${item.title}」",
                    actionLabel = "撤销",
                    duration = SnackbarDuration.Short,
                )
                if (result == SnackbarResult.ActionPerformed) return@launch
                delete(item.id)
                onDeleted(item.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // Restore the row immediately, even while the error snackbar is visible.
                pendingIds.remove(item.id)
                if (!onUnauthorized(error)) {
                    snackbarHostState.showSnackbar(
                        message = "删除失败: ${errorText(error)}",
                        duration = SnackbarDuration.Short,
                    )
                }
            } finally {
                pendingIds.remove(item.id)
            }
        }
        jobs[item.id] = job
        job.invokeOnCompletion {
            if (jobs[item.id] === job) {
                jobs.remove(item.id)
                pendingIds.remove(item.id)
            }
        }
        job.start()
    }

    fun cancel(id: Int) {
        jobs[id]?.cancel()
    }

    fun close() {
        closed = true
        jobs.values.toList().forEach { it.cancel() }
        jobs.clear()
        pendingIds.clear()
    }
}
