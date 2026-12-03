package ru.fhnb.iotkiosk

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.nio.charset.Charset
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun fetchPageTitle(address: String): String? = withContext(Dispatchers.IO) {
    var current = URI(httpsAddress(address))
    repeat(MAX_REDIRECTS + 1) {
        require(current.scheme.equals("https", ignoreCase = true) && current.userInfo == null) {
            "Redirect must use HTTPS"
        }
        val connection = current.toURL().openConnection() as HttpsURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.instanceFollowRedirects = false
        try {
            val status = connection.responseCode
            if (status in 300..399) {
                val location = connection.getHeaderField("Location") ?: return@withContext null
                current = current.resolve(location)
                return@repeat
            }
            if (status !in 200..299) throw IOException("HTTP $status")
            return@withContext parseDocumentTitle(
                readDocument(connection, documentCharset(connection.contentType))
            )
        } finally {
            connection.disconnect()
        }
    }
    throw IOException("Too many redirects")
}

internal fun parseDocumentTitle(document: String): String? {
    val raw = Regex("(?is)<title\\b[^>]*>(.*?)</title\\s*>")
        .find(document)?.groupValues?.getOrNull(1)
        ?.replace(Regex("(?is)<[^>]*>"), " ")
        ?.let(::decodeTitleEntities)
        ?.replace(Regex("\\s+"), " ")
        ?.trim()
        ?.take(120)
    return raw?.takeIf(String::isNotBlank)
}

private fun readDocument(connection: HttpsURLConnection, charset: Charset): String {
    val output = ByteArrayOutputStream()
    connection.inputStream.use { input ->
        val buffer = ByteArray(8192)
        var remaining = MAX_DOCUMENT_BYTES
        while (remaining > 0) {
            val count = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (count <= 0) break
            output.write(buffer, 0, count)
            remaining -= count
        }
    }
    return output.toString(charset.name())
}

private fun documentCharset(contentType: String?): Charset {
    val name = contentType?.let {
        Regex("""(?i)charset\s*=\s*["']?([^;"'\s]+)""")
            .find(it)?.groupValues?.getOrNull(1)
    } ?: return Charsets.UTF_8
    return try {
        Charset.forName(name)
    } catch (_: IllegalArgumentException) {
        Charsets.UTF_8
    }
}

private fun decodeTitleEntities(value: String): String = Regex(
    "&(?:amp|lt|gt|quot|apos|#39|#x[0-9a-f]+|#[0-9]+);",
    RegexOption.IGNORE_CASE
).replace(value) { match ->
    when (val entity = match.value.lowercase()) {
        "&amp;" -> "&"

        "&lt;" -> "<"

        "&gt;" -> ">"

        "&quot;" -> "\""

        "&apos;", "&#39;" -> "'"

        else -> {
            val codePoint = if (entity.startsWith("&#x")) {
                entity.substring(3, entity.length - 1).toIntOrNull(16)
            } else {
                entity.substring(2, entity.length - 1).toIntOrNull()
            }
            codePoint?.takeIf { Character.isValidCodePoint(it) }?.let {
                Character.toString(it)
            } ?: match.value
        }
    }
}

private const val CONNECT_TIMEOUT_MS = 5_000
private const val READ_TIMEOUT_MS = 5_000
private const val MAX_REDIRECTS = 4
private const val MAX_DOCUMENT_BYTES = 256 * 1024
