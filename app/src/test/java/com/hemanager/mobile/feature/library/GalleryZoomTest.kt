package com.hemanager.mobile.feature.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryZoomTest {
    @Test fun snappedRowsUseTheSameWholePixelsEvenDeepInTheWall() {
        val pitch = galleryRowHeight(3054, 7).toFloat()
        assertEquals(436f, pitch, 0f)
        val anchor = ZoomAnchor(7004, .5f)
        val top = galleryTop(anchor, 7, pitch, 600f, 1671, 7200)
        assertEquals(382f, top + 1000 * pitch, 0f)
    }

    @Test fun integerColumnEdgesFillTheWidthWithoutMovingTheLastTile() {
        assertEquals(listOf(0, 436, 872, 1309, 1745, 2181, 2617, 3054),
            (0..7).map { galleryColumnEdge(3054, 7, it) })
        for (columns in 3..7) for (width in 1075..1085) {
            val edges = (0..columns).map { galleryColumnEdge(width, columns, it) }
            assertEquals(0, edges.first())
            assertEquals(width, edges.last())
            val widths = edges.zipWithNext { left, right -> right - left }
            assertTrue(widths.max() - widths.min() <= 1)
        }
    }

    @Test fun focalPointPreservesFractionInsidePhoto() {
        val anchor = ZoomAnchor(71, .3f)
        for (columns in 3..7) {
            val pitch = 1200f / columns
            val y = galleryTop(anchor, columns, pitch, 320f, 800, 160)
            assertEquals(320f, y + (anchor.index / columns + anchor.fractionY) * pitch, .01f)
        }
    }

    @Test fun clampsAtEdgesAndShortAlbums() {
        assertEquals(0f, galleryTop(ZoomAnchor(1, .5f), 5, 100f, 400f, 500, 80), .01f)
        assertEquals(-1100f, galleryTop(ZoomAnchor(79, .5f), 5, 100f, 100f, 500, 80), .01f)
        assertEquals(0f, galleryTop(ZoomAnchor(2, .5f), 5, 100f, 0f, 500, 3), .01f)
    }

    @Test fun continuousZoomClampsToSupportedRange() {
        assertEquals(7f, zoomColumns(5f, .45f), .001f)
        assertEquals(3f, zoomColumns(5f, 2.4f), .001f)
        assertEquals(6.25f, zoomColumns(5f, .8f), .001f)
    }
}
