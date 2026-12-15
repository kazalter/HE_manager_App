package com.hemanager.mobile.feature.library

import android.content.ContextWrapper
import android.content.Intent
import android.os.Parcel
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hemanager.mobile.data.media.MediaPagingState
import com.hemanager.mobile.data.media.MediaQuery
import com.hemanager.mobile.data.media.PhotoPlaylist
import com.hemanager.mobile.data.media.ServerMediaPageLoader
import com.hemanager.mobile.feature.tools.NativeApi
import com.hemanager.mobile.feature.tools.obj
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Exercise the actual reader Intent and HTTP paging against tests/tools_fixture.py. */
@RunWith(AndroidJUnit4::class)
class PhotoPlaylistIntegrationTest {
    @Test fun opensFilteredImagesAcrossPageBoundary() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "com.hemanager.mobile.uitest")
        val server = "http://127.0.0.1:18010"
        val token = "qa-token"
        val api = NativeApi(server, token)
        val previous = mutableMapOf<Int, String>()
        try {
            for (id in 3..55) {
                previous[id] = api.get("/media/$id").getString("media_type")
                api.send("/media/$id", obj("media_type" to "image"), "PATCH")
            }
            val query = MediaQuery(mediaType = "image", search = "QA media")
            val first = ServerMediaPageLoader(server, token).load(query, 48, 0)
            val state = MediaPagingState(query = query, items = first.items, totalCount = first.totalCount)
            lateinit var launch: Intent
            val capture = object : ContextWrapper(context) {
                override fun startActivity(intent: Intent) { launch = intent }
            }
            openItem(capture, first.items.last(), server, token, playlist = first.items, libraryPage = state)
            val parcel = Parcel.obtain()
            val received = try {
                launch.writeToParcel(parcel, 0)
                parcel.setDataPosition(0)
                Intent.CREATOR.createFromParcel(parcel).apply { setExtrasClassLoader(context.classLoader) }
            } finally {
                parcel.recycle()
            }
            val id = received.getIntExtra("id", 0)
            val playlist = PhotoPlaylist.fromIntent(received, id, server, token)
            assertEquals(53, playlist.total)
            assertEquals(47, playlist.startIndex(id))
            assertEquals(50, playlist.idAt(47))
            assertEquals(51, playlist.idAt(48))
            assertEquals(55, playlist.idAt(52))
            assertEquals(50, playlist.idAt(47))

            val second = ServerMediaPageLoader(server, token).load(query, 48, 48)
            val wall = state.copy(items = first.items + second.items)
            openItem(capture, wall.items[48], server, token, playlist = wall.items, libraryPage = wall)
            assertEquals(5, launch.getIntArrayExtra("playlist_ids")?.size)
            val later = PhotoPlaylist.fromIntent(launch, 51, server, token)
            assertEquals(48, later.startIndex(51))
            assertEquals(51, later.cachedId(48))
            assertEquals(50, later.idAt(47))
        } finally {
            previous.forEach { (id, type) -> api.send("/media/$id", obj("media_type" to type), "PATCH") }
        }
    }
}
