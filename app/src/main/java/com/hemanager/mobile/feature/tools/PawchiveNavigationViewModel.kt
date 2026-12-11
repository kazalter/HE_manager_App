package com.hemanager.mobile.feature.tools

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import java.security.MessageDigest

/** Keeps the open post across recreation even while account permissions reload. */
internal class PawchiveNavigationViewModel(private val savedState: SavedStateHandle) : ViewModel() {
    var openedJson by mutableStateOf(savedState.get<String>(OPENED_POST))
        private set
    var viewerIndex by mutableIntStateOf(
        if (openedJson == null) -1 else (savedState.get<Int>(VIEWER_INDEX) ?: -1).coerceAtLeast(-1)
    )
        private set

    fun openPost(json: String) {
        if (openedJson != json) closeReader()
        openedJson = json
        savedState[OPENED_POST] = json
    }

    fun closePost() {
        closeReader()
        openedJson = null
        savedState[OPENED_POST] = null
    }

    fun showAttachment(index: Int) {
        if (openedJson == null || index < 0) return
        viewerIndex = index
        savedState[VIEWER_INDEX] = index
    }

    fun closeReader() {
        viewerIndex = -1
        savedState[VIEWER_INDEX] = -1
    }

    private companion object {
        const val OPENED_POST = "opened_post"
        const val VIEWER_INDEX = "viewer_index"
    }
}

/** Credential changes select a new state store without saving credentials in it. */
internal fun pawchiveNavigationKey(server: String, token: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest("$server\u0000$token".toByteArray(Charsets.UTF_8))
    return "pawchive_navigation_" + digest.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
}
