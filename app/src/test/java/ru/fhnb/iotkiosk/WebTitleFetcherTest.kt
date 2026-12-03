package ru.fhnb.iotkiosk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebTitleFetcherTest {
    @Test
    fun extractsAndNormalizesTitleText() {
        assertEquals(
            "Devices & rooms",
            parseDocumentTitle("<HTML><head><title lang='en'> Devices &amp; rooms </title></head>")
        )
    }

    @Test
    fun ignoresMissingOrBlankTitleAndLimitsLength() {
        assertNull(parseDocumentTitle("<html><head></head></html>"))
        assertNull(parseDocumentTitle("<title>  </title>"))
        assertEquals(120, parseDocumentTitle("<title>${"x".repeat(140)}</title>")?.length)
    }
}
