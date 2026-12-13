package com.hemanager.mobile.feature.library

import org.junit.Assert.assertEquals
import org.junit.Test

class GalleryZoomTest {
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
