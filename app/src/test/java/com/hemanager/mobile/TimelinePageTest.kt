package com.hemanager.mobile

import com.hemanager.mobile.player.data.*
import com.hemanager.mobile.player.ui.previewLeft
import com.hemanager.mobile.ui.host.pageCount
import com.hemanager.mobile.ui.host.pageIndex
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class TimelinePageTest {
    private val vtt = """
        WEBVTT

        00:00:00.000 --> 00:00:02.000
        thumb_1.4_0.jpg#xywh=0,0,160,90

        00:00:02.000 --> 00:00:02.433
        thumb_1.4_1.jpg#xywh=160,0,160,90
    """.trimIndent()

    @Test fun selectByTimestampAndRespectSheetBoundaries() {
        val cues = parsePreview(vtt.replace("\n", "\r\n"), "thumb_1.4.jpg")
        assertEquals(2, cues.size)
        assertEquals("thumb_1.4_0.jpg", cues.atPosition(1999)?.sheet)
        assertEquals(160, cues.atPosition(2000)?.x)
        assertEquals(2433L, cues.atPosition(2433)?.end)
        assertNull(cues.atPosition(-1))
        assertTrue(parsePreview(vtt, "other.jpg").isEmpty())
        assertTrue(parsePreview(vtt.replace("thumb_", "https://example.org/"), "thumb_1.4.jpg").isEmpty())
        assertTrue(parsePreview(vtt.replace("160,90", "0,90"), "thumb_1.4.jpg").isEmpty())
    }

    @Test fun previewUsesAuthenticatedMobilePathsAndHandlesMissingData() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(vtt))
            server.enqueue(MockResponse().setBody("pixels"))
            server.enqueue(MockResponse().setResponseCode(404))
            val api = TimelinePreview(server.url("/").toString(), "test-token")
            val cue = api.index("thumb_1.4.jpg").last()
            assertEquals("pixels", api.sheet(cue)?.decodeToString())
            assertTrue(api.index("missing.jpg").isEmpty())
            assertTrue(api.index("../escape.jpg").isEmpty())
            assertEquals(3, server.requestCount)
            listOf("thumb_1.4.vtt","thumb_1.4_1.jpg","missing.vtt").forEach {
                val request = server.takeRequest()
                assertEquals("/mobile/thumbnails/$it", request.path)
                assertEquals("Bearer test-token", request.getHeader("Authorization"))
            }
        }
    }

    @Test fun previewTracksPlayheadAndStaysInsideSafeBounds() {
        assertEquals(0, previewLeft(5f, 160, 600))
        assertEquals(220, previewLeft(300f, 160, 600))
        assertEquals(440, previewLeft(598f, 160, 600))
        assertEquals(0, previewLeft(20f, 160, 100))
    }

    @Test fun inputsAreOneBasedAndBounded() {
        assertEquals(1, pageCount(0, 24))
        assertEquals(2, pageCount(48, 24))
        assertEquals(3, pageCount(49, 24))
        assertEquals(0, pageIndex("1", 3))
        assertEquals(2, pageIndex("3", 3))
        for (input in listOf("", "0", "4", "-1", "9999999999")) assertNull(pageIndex(input, 3))
    }
}
