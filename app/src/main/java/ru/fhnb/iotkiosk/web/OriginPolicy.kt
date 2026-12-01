package ru.fhnb.iotkiosk.web

import java.net.URI
import java.util.Locale

internal class OriginPolicy {
    private val domains = setOf("yandex.ru", "yandex.net", "ya.ru", "yastatic.net")
    private var extraOrigins = emptySet<String>()

    fun origin(url: String?): String? {
        val uri = parsed(url) ?: return null
        if (!uri.scheme.equals("https", true)) return null
        val host = uri.host.lowercase(Locale.ROOT)
        val port = uri.port
        return "https://$host" + if (port == -1 || port == 443) "" else ":$port"
    }

    fun allowed(url: String?): Boolean {
        val canonical = origin(url) ?: return false
        return canonical in extraOrigins || domains.any {
            canonical == "https://$it" || canonical.endsWith(".$it")
        }
    }

    fun setAllowedOrigins(origins: Set<String>) {
        extraOrigins = origins.asSequence().mapNotNull(::origin).take(32).toSet()
    }

    fun webViewOrigins(): Set<String> = extraOrigins + domains.flatMap {
        listOf("https://$it", "https://*.$it")
    }

    fun externalAllowed(url: String): Boolean {
        val uri = parsed(url) ?: return false
        return uri.scheme.equals("https", true) || uri.scheme.equals("http", true)
    }

    private fun parsed(url: String?): URI? {
        if (url == null || url.length > 8_192) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.rawUserInfo != null || uri.host == null) return null
        if (uri.port != -1 && uri.port !in 1..65535) return null
        return uri
    }
}
