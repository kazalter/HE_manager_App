package com.hemanager.mobile

import com.hemanager.mobile.ui.host.pageCount
import com.hemanager.mobile.ui.host.pageIndex
import org.junit.Assert.*
import org.junit.Test

class TimelinePageTest {
    @Test fun inputsAreOneBasedAndBounded() {
        assertEquals(1, pageCount(0, 24))
        assertEquals(2, pageCount(48, 24))
        assertEquals(3, pageCount(49, 24))
        assertEquals(0, pageIndex("1", 3))
        assertEquals(2, pageIndex("3", 3))
        for (input in listOf("", "0", "4", "-1", "9999999999")) assertNull(pageIndex(input, 3))
    }
}
