package ru.fhnb.iotkiosk

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OptionsTest {
    @Test
    fun storedValuesRoundTripIncludingFractionalScale() {
        for (scale in 80..160) {
            val saved =
                Options(
                    url = "https://panel.example:8443/app#overview",
                    theme = "amoled",
                    locale = "en",
                    orientation = "landscape",
                    zoom = 170,
                    scale = scale,
                    brightness = 35,
                    shortcuts = listOf("https://one.example", "https://two.example"),
                    gestures = false,
                    immersive = false
                )
            assertEquals("scale=$scale", saved, Options.parse(JSONObject(saved.json().toString())))
        }
    }

    @Test
    fun minimalSchemaOneDocumentUsesPanelDefaults() {
        val source = JSONObject().put("schema", 1).put("kiosk", JSONObject().put("url", START_URL))
        assertEquals(Options(), Options.parse(source))
    }

    @Test
    fun importRejectsUnknownSchemaAndUnsafeShortcut() {
        assertThrows(IllegalArgumentException::class.java) {
            Options.parse(Options().json().put("schema", 2))
        }
        val source = Options().json()
        source.getJSONObject("kiosk").put("tabs", JSONArray().put("file:///data/example"))
        assertThrows(IllegalArgumentException::class.java) { Options.parse(source) }
    }

    @Test
    fun importLimitsTabsAndRemovesDuplicateEntries() {
        val source = Options().json()
        val tabs = JSONArray().put("https://a.example").put("https://a.example")
        source.getJSONObject("kiosk").put("tabs", tabs)
        assertEquals(listOf("https://a.example"), Options.parse(source).shortcuts)
        repeat(15) { tabs.put("https://b.example/$it") }
        assertThrows(IllegalArgumentException::class.java) { Options.parse(source) }
    }

    @Test
    fun shortcutTitlesRoundTripAndLegacyDocumentsRemainValid() {
        val saved = Options(
            shortcuts = listOf("https://one.example", "https://two.example"),
            shortcutTitles = mapOf("https://one.example" to "Kitchen")
        )
        assertEquals(saved, Options.parse(JSONObject(saved.json().toString())))

        val legacy = Options().json()
        legacy.getJSONObject("kiosk").remove("tabTitles")
        assertEquals(emptyMap<String, String>(), Options.parse(legacy).shortcutTitles)
    }

    @Test
    fun pageScaleAndSiteVersionRoundTripAndClamp() {
        val saved = Options(zoom = 30, pageScale = 55, uaMode = "tablet")
        val parsed = Options.parse(JSONObject(saved.json().toString()))
        assertEquals(saved, parsed)
        assertEquals("tablet", parsed.userAgent)

        val legacy = Options().json()
        legacy.getJSONObject("kiosk").remove("pageScale")
        assertEquals(100, Options.parse(legacy).pageScale)

        val extreme = Options().json()
        extreme.getJSONObject("kiosk").put("pageScale", 5).put("textZoom", 10)
        assertEquals(30, Options.parse(extreme).pageScale)
        assertEquals(30, Options.parse(extreme).zoom)

        val unknown = Options().json()
        unknown.getJSONObject("kiosk").put("ua", "watch")
        assertThrows(IllegalArgumentException::class.java) { Options.parse(unknown) }
    }

    @Test
    fun originPreservesPortAndRejectsCredentialBearingUrl() {
        assertEquals("https://a.example", origin("HTTPS://A.EXAMPLE:443/path?q=1"))
        assertEquals("https://a.example:8443", origin("https://a.example:8443/path"))
        assertThrows(IllegalArgumentException::class.java) {
            httpsAddress("https://a.example@b.example")
        }
        assertThrows(IllegalArgumentException::class.java) { httpsAddress("http://a.example") }
    }
}
