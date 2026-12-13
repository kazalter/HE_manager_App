package com.hemanager.mobile

import org.junit.Assert.*
import org.junit.Test

class ViewingMeterTest {
    private val reports = mutableListOf<ViewingReport>()
    private fun meter(manga: Boolean) = ViewingMeter(manga) { reports.add(it) }.apply {
        rules = ViewingRules(60, 30, 60, 3, 180, 30)
    }

    @Test fun shortVideoCountsWallTimeAndRejectsSeek() {
        val m = meter(false)
        for (n in 0L..11) m.sampleVideo(n * 250, n * 500, 10000, 2f)
        assertTrue(reports.isEmpty())
        m.sampleVideo(3000, 6000, 10000, 2f)
        assertEquals(3000L, reports.single().ms)
        m.interrupt()
        m.sampleVideo(3250, 9800, 10000, 1f)
        assertFalse(reports.last().completed)
        m.interrupt()
        m.sampleVideo(3500, 9300, 10000, 1f)
        m.sampleVideo(3750, 9550, 10000, 1f)
        assertTrue(reports.last().completed)
        assertEquals(reports.first().visit, reports.last().visit)
    }

    @Test fun mangaNeedsLoadedPagesTimeAndResetsAfterInactivity() {
        val m = meter(true)
        for (i in 0L..130) m.samplePage(i * 500, -1, 5)
        for (i in 131L..253) m.samplePage(i * 500, (i % 2).toInt(), 5)
        assertTrue(reports.isEmpty())
        m.samplePage(127000, 2, 5)
        assertEquals(3, reports.single().pages)
        m.samplePage(127500, 4, 5)
        assertTrue(reports.last().completed)
        for (i in 256L..650) m.samplePage(i * 500, 4, 5)
        m.interrupt()
        assertEquals(242000L, reports.last().ms)
        for (i in 0L..125) m.samplePage(2400000 + i * 500, (i % 3).toInt(), 5)
        assertNotEquals(reports.first().visit, reports.last().visit)
        assertFalse(reports.last().completed)
    }

    @Test fun retryUsesSameIdAndMonotonicTime() {
        val m = meter(false)
        for (n in 0L..12) m.sampleVideo(n * 250, n * 250, 10000, 1f)
        m.failed(reports.single(), 3000)
        for (n in 13L..32) m.sampleVideo(n * 250, n * 250, 10000, 1f)
        assertEquals(2, reports.size)
        assertEquals(reports.first().visit, reports.last().visit)
        assertEquals(8000L, reports.last().ms)
    }
}
