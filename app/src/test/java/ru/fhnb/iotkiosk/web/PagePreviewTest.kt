package ru.fhnb.iotkiosk.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PagePreviewTest {
    @Test
    fun limitsLongestEdgeWithoutUpscalingOrDroppingThinViewports() {
        assertEquals(405 to 720, previewSize(750, 1334))
        assertEquals(720 to 405, previewSize(1334, 750))
        assertEquals(320 to 480, previewSize(320, 480))
        assertEquals(1 to 720, previewSize(1, 2000))
        assertNull(previewSize(0, 100))
    }
}
