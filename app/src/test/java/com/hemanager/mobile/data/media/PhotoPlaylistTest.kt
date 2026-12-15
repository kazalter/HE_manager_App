package com.hemanager.mobile.data.media

import com.hemanager.mobile.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class PhotoPlaylistTest {
    private val query = MediaQuery(mediaType = "image", search = "夏", sort = "rating",
        favorites = true, status = "viewed", source = "local")

    @Test fun crossesBothEdgesAndJumpsWithoutLoadingIntermediateBatches() {
        val offsets = mutableListOf<Int>()
        val playlist = PhotoPlaylist(query, 201, 48, IntArray(48) { 952 - it },
            MediaPageLoader { actual, limit, offset ->
                assertEquals(query, actual)
                assertEquals(48, limit)
                offsets += offset
                val items = (offset until minOf(offset + limit, 201)).map {
                    MediaItem(id = 1000 - it, mediaType = "image")
                }
                MediaPage(items, 201, offset)
            })

        assertEquals(48, playlist.startIndex(952))
        assertEquals(952, playlist.idAt(48))
        assertNull(playlist.cachedId(47))
        assertEquals(953, playlist.idAt(47))
        assertEquals(952, playlist.idAt(48))
        assertEquals(905, playlist.idAt(95))
        assertEquals(904, playlist.idAt(96))
        assertEquals(903, playlist.idAt(97))
        assertEquals(800, playlist.idAt(200))
        assertThrows(IllegalArgumentException::class.java) { playlist.idAt(201) }
        assertEquals(listOf(0, 96, 192), offsets)
    }

    @Test fun failureDoesNotCacheTheWrongImageOrPreventRetry() {
        var attempts = 0
        val playlist = PhotoPlaylist(query, 49, 0, IntArray(48) { it + 1 },
            MediaPageLoader { _, _, offset ->
                assertEquals(48, offset)
                if (++attempts == 1) throw IOException("offline")
                MediaPage(listOf(MediaItem(id = 123, mediaType = "image")), 49, offset)
            })

        assertEquals(48, playlist.idAt(47))
        assertThrows(IOException::class.java) { playlist.idAt(48) }
        assertNull(playlist.cachedId(48))
        assertEquals(123, playlist.idAt(48))
        assertEquals(123, playlist.cachedId(48))
        assertEquals(2, attempts)
    }

    @Test fun fixedPlaylistsKeepTheirOwnOrderEvenWhenLongerThanOneLibraryPage() {
        val playlist = PhotoPlaylist(null, 70, 0, IntArray(70) { 100 - it },
            MediaPageLoader { _, _, _ -> error("Unexpected library request") })
        assertEquals(68, playlist.startIndex(32))
        assertEquals(32, playlist.idAt(68))
    }
}
