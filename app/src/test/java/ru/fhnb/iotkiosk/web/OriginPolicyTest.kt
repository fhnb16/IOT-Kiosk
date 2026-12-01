package ru.fhnb.iotkiosk.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OriginPolicyTest {
    private val policy = OriginPolicy()

    @Test
    fun yandexHostsRequireHttpsAndTheDefaultPort() {
        assertTrue(policy.allowed("https://yandex.ru/iot"))
        assertTrue(policy.allowed("https://iot.YANDEX.ru:443/dashboard"))
        assertTrue(policy.allowed("https://passport.yandex.ru"))
        assertTrue(policy.allowed("https://ya.ru"))
        assertFalse(policy.allowed("https://iot.yandex.ru:444/"))
        assertFalse(policy.allowed("http://yandex.ru/"))
    }

    @Test
    fun deceptiveAndMalformedOriginsAreRejected() {
        val rejected = listOf(
            "https://not-yandex.ru",
            "https://yandex.ru.evil.example",
            "https://evil.example/yandex.ru",
            "https://evil.example@yandex.ru",
            "https://yandex.ru@evil.example",
            "https://yandex.ru:99999",
            "https://evil.example\\@yandex.ru",
            "data:text/html,hi",
            "javascript:alert(1)"
        )
        rejected.forEach { assertFalse(it, policy.allowed(it)) }
    }

    @Test
    fun customOriginMatchesOnlyItsExactHostAndPortAndCanBeRevoked() {
        policy.setAllowedOrigins(setOf("https://panel.example:8443/dashboard"))
        assertTrue(policy.allowed("https://panel.example:8443/other"))
        assertFalse(policy.allowed("https://panel.example/"))
        assertFalse(policy.allowed("https://sub.panel.example:8443/"))
        assertEquals("https://panel.example:8443", policy.origin("https://PANEL.example:8443/a"))
        assertTrue(policy.webViewOrigins().contains("https://panel.example:8443"))
        policy.setAllowedOrigins(emptySet())
        assertFalse(policy.allowed("https://panel.example:8443/"))
    }
}
