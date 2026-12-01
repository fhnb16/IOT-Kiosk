package ru.fhnb.iotkiosk

import android.util.AtomicFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

internal object UpdateHttp {
    private const val JSON_LIMIT = 512 * 1024
    private val hosts =
        setOf(
            "api.github.com",
            "github.com",
            "release-assets.githubusercontent.com",
            "objects.githubusercontent.com"
        )
    private val redirects = setOf(301, 302, 303, 307, 308)

    fun <T> open(url: String, headers: Map<String, String>, handle: (HttpsURLConnection) -> T): T {
        var target = URL(url)
        repeat(5) {
            require(
                target.protocol == "https" && target.userInfo == null &&
                    target.port in setOf(-1, 443)
            )
            require(target.host in hosts)
            val connection = target.openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 12_000
                connection.readTimeout = 25_000
                connection.setRequestProperty("User-Agent", "IOT-Kiosk")
                connection.setRequestProperty("Accept-Encoding", "identity")
                headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
                if (connection.responseCode in redirects) {
                    target =
                        URL(
                            target,
                            connection.getHeaderField("Location")
                                ?: throw IOException("Invalid redirect")
                        )
                } else {
                    return handle(connection)
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    fun json(dir: File, slot: String, url: String): JSONObject {
        val cache = AtomicFile(File(dir, "metadata-$slot.json"))
        val previous = runCatching {
            val cached = JSONObject(cache.openRead().use { limitedText(it, JSON_LIMIT * 2) })
            cached.takeIf {
                it.getString("url") == url && it.getString("etag").isNotBlank() &&
                    it.has("body")
            }
        }.getOrNull()
        val headers = previous?.let { mapOf("If-None-Match" to it.getString("etag")) }.orEmpty()
        return open(url, headers) { response ->
            when (val status = response.responseCode) {
                304 -> previous?.getJSONObject("body")
                    ?: throw IOException("No cached GitHub metadata")

                200 -> {
                    val content = response.inputStream.use {
                        JSONObject(limitedText(it, JSON_LIMIT))
                    }
                    val etag = response.getHeaderField("ETag")
                    if (!etag.isNullOrBlank() && etag.length <= 256) {
                        val envelope = JSONObject().put(
                            "url",
                            url
                        ).put("etag", etag).put("body", content)
                        val stream = cache.startWrite()
                        try {
                            stream.write(envelope.toString().toByteArray(Charsets.UTF_8))
                            cache.finishWrite(stream)
                        } catch (error: IOException) {
                            cache.failWrite(stream)
                            android.util.Log.w(
                                "IOTKiosk",
                                "Update metadata cache write failed",
                                error
                            )
                        }
                    } else {
                        cache.delete()
                    }
                    content
                }

                else -> throw IOException("GitHub · HTTP $status")
            }
        }
    }

    private fun limitedText(input: InputStream, limit: Int): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(count <= limit - output.size()) { "Metadata exceeds size limit" }
            output.write(buffer, 0, count)
        }
        return output.toString("UTF-8")
    }
}

/** Whether the body may extend an existing partial download or must start at byte zero. */
internal fun transferOffset(
    status: Int,
    requested: Long,
    size: Long,
    range: String?,
    length: Long
): Long {
    require(size > 0 && requested in 0 until size) { "Invalid download offset" }
    val start = when (status) {
        200 -> 0L

        206 -> {
            require(range == "bytes $requested-${size - 1}/$size") { "Invalid Content-Range" }
            requested
        }

        else -> throw IOException("GitHub · HTTP $status")
    }
    require(length == -1L || length == size - start) { "Unexpected APK length" }
    return start
}
