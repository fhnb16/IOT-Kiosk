package ru.fhnb.iotkiosk

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ScopedCssTest {
    @Test
    fun acceptsUserPositioningRuleWithImportant() {
        assertEquals(
            """
            .home-household-layout-iot__body {
              top: 0 !important;
            }
            """.trimIndent(),
            ScopedCss.normalize(".home-household-layout-iot__body {top:0 !important; }")
        )
    }

    @Test
    fun normalizesSelectorAndLayoutDeclarations() {
        assertEquals(
            """
            .card > .row {
              display: grid;
              gap: clamp(4px, 2vw, 16px);
            }
            """.trimIndent(),
            ScopedCss.normalize(".card > .row{DISPLAY:grid; gap:clamp(4px, 2vw, 16px)}")
        )
    }

    @Test
    fun rejectsResourcesAndCssGrammarEscapes() {
        val unsafe = listOf(
            "@import 'https://outside.example/unsafe.css';",
            ".card { background: url(https://outside.example/image); }",
            ".card { color: url(https://outside.example/image); }",
            ".card { color: u\\72l(https://outside.example/image); }",
            ".card { color: u/**/rl(red); }",
            ".card { --payload: red; }",
            ".card { color: var(--payload); }",
            ".card { color: red; } @font-face { font-family: x; }"
        )
        for (source in unsafe) {
            assertThrows(source, IllegalArgumentException::class.java) {
                ScopedCss.normalize(source)
            }
        }
    }

    @Test
    fun requiresExactCanonicalHttpsOrigin() {
        fun profile(origin: String) = JSONObject().put(
            ScopedCss.KEY,
            JSONObject().put(origin, JSONObject().put("enabled", true).put("css", "p{color:red}"))
        )
        ScopedCss.validate(profile("https://panel.example:8443"))
        for (bad in listOf("https://panel.example/", "http://panel.example", "https://*.example")) {
            assertThrows(IllegalArgumentException::class.java) { ScopedCss.validate(profile(bad)) }
        }
    }
}
