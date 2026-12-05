package ru.fhnb.iotkiosk

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Base64
import android.util.Log
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.BindException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/** One local administration session with a fixed deadline and an explicit close operation. */
internal class LanSession(private val context: Context, private val controller: LanController) :
    AutoCloseable {
    @Volatile private var listener: ServerSocket? = null

    @Volatile private var client: Socket? = null

    @Volatile private var closed = false

    @Volatile private var expiresAt = 0L
    private var nextAction = 0L
    private var nextPreview = 0L
    private val random = SecureRandom()
    private val pin = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000))
    private val secret = Base64.encodeToString(
        ByteArray(24).also(random::nextBytes),
        Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
    )
    private val failures = mutableMapOf<String, Pair<Int, Long>>()
    private var totalPinFailures = 0
    private val clock get() = android.os.SystemClock.elapsedRealtime()

    // This thread owns the server socket and records failures before its final cleanup.
    @Suppress("TooGenericExceptionCaught")
    fun open(port: Int = DEFAULT_PORT): String {
        require(port in 1024..65535)
        check(!closed && listener == null) { "Session closed" }
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val network = cm.activeNetwork ?: error("Wi-Fi / Ethernet")
        val transport = cm.getNetworkCapabilities(network) ?: error("Network")
        require(
            transport.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                transport.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        ) {
            "Wi-Fi / Ethernet"
        }
        val link = cm.getLinkProperties(network)?.linkAddresses?.firstOrNull {
            it.address is Inet4Address && it.address.isSiteLocalAddress
        } ?: error("Private IPv4")
        val server = bind(link.address, port)
        synchronized(this) {
            if (closed || listener != null) {
                server.close()
                error("Session closed")
            }
            expiresAt = clock + TimeUnit.MINUTES.toMillis(15)
            listener = server
        }
        val authority = "${link.address.hostAddress}:${server.localPort}"
        Log.i(TAG, "Local server listening on port ${server.localPort}")
        Thread({
            try {
                while (valid()) {
                    server.soTimeout = (expiresAt - clock).coerceAtLeast(1L).toInt()
                    val socket = try {
                        server.accept()
                    } catch (_: java.net.SocketTimeoutException) {
                        continue
                    }
                    socket.use {
                        client = it
                        try {
                            it.soTimeout = 4_000
                            if (valid() &&
                                sameSubnet(link.address, it.inetAddress, link.prefixLength)
                            ) {
                                handle(it, authority)
                            }
                        } catch (_: IOException) {
                            // A peer can drop its connection at any time.
                        } finally {
                            client = null
                        }
                    }
                }
            } catch (error: Exception) {
                if (!closed) Log.w(TAG, "Local server stopped", error)
            } finally {
                close(if (clock >= expiresAt) "expired" else "listener exited")
            }
        }, "panel-local-settings").apply { isDaemon = true }.start()
        return "http://$authority/\n$pin"
    }

    private fun bind(address: InetAddress, port: Int): ServerSocket {
        fun attempt(portNumber: Int): ServerSocket {
            val server = ServerSocket()
            try {
                server.bind(InetSocketAddress(address, portNumber), 4)
                return server
            } catch (error: IOException) {
                server.close()
                throw error
            }
        }
        return try {
            attempt(port)
        } catch (_: BindException) {
            attempt(0)
        }
    }

    private fun sameSubnet(local: InetAddress, remote: InetAddress, prefix: Int): Boolean {
        val a = local.address
        val b = remote.address
        return a.size == 4 && b.size == 4 && remote.isSiteLocalAddress && (0 until prefix).all {
            val mask = 1 shl (7 - it % 8)
            (a[it / 8].toInt() and mask) == (b[it / 8].toInt() and mask)
        }
    }

    // Unexpected application errors get a generic HTTP 500 response with no local details.
    @Suppress("TooGenericExceptionCaught")
    private fun handle(socket: Socket, authority: String) {
        val input = BufferedInputStream(socket.getInputStream())
        var remaining = 8192
        val deadline = clock + 5_000
        fun boundedRead() {
            val wait = deadline - clock
            if (wait <= 0) throw IOException("Request deadline")
            socket.soTimeout = wait.toInt()
        }
        fun line(): String {
            val out = ByteArrayOutputStream()
            while (remaining-- > 0) {
                if (input.available() == 0) boundedRead()
                if (clock >= deadline) throw IOException("Request deadline")
                when (val c = input.read()) {
                    -1 -> throw IOException("EOF")
                    10 -> return out.toString("US-ASCII").trimEnd('\r')
                    else -> out.write(c)
                }
            }
            throw LanError("431 Request Header Fields Too Large", "header_size")
        }
        fun respond(status: String, data: ByteArray, type: String = "application/json") {
            val head = buildString {
                append("HTTP/1.1 $status\r\n")
                append("Content-Type: $type")
                if (!type.startsWith("image/")) append("; charset=utf-8")
                append("\r\n")
                append("Content-Length: ${data.size}\r\n")
                append("Cache-Control: no-store\r\n")
                append("X-Content-Type-Options: nosniff\r\n")
                append("Referrer-Policy: no-referrer\r\n")
                append("Content-Security-Policy: default-src 'none'; script-src 'self'; ")
                append("style-src 'unsafe-inline'; connect-src 'self'; img-src 'self'; ")
                append("frame-ancestors 'none'; form-action 'none'; base-uri 'none'\r\n")
                append("Permissions-Policy: camera=(), microphone=(), geolocation=()\r\n")
                append("Connection: close\r\n\r\n")
            }
            socket.getOutputStream().apply {
                write(head.toByteArray(Charsets.US_ASCII))
                write(data)
                flush()
            }
        }
        try {
            val request = line().split(' ')
            if (request.size != 3 ||
                request[2] != "HTTP/1.1"
            ) {
                throw LanError("400 Bad Request", "bad_request")
            }
            val header = mutableMapOf<String, String>()
            while (true) {
                val raw = line()
                if (raw.isEmpty()) break
                val name = raw.substringBefore(':').lowercase(java.util.Locale.ROOT)
                if (':' !in raw || !headerName.matches(name) || name in header) {
                    throw LanError("400 Bad Request", "bad_request")
                }
                header[name] = raw.substringAfter(':').trim()
            }
            if (!valid()) throw LanError("403 Forbidden", "session_closed")
            if (header["host"] != authority ||
                header["origin"]?.let { it != "http://$authority" } == true ||
                header["sec-fetch-site"] == "cross-site"
            ) {
                throw LanError("403 Forbidden", "origin_mismatch")
            }
            val (method, path) = request
            if (method == "GET" && path in setOf("/", "/remote.js")) {
                val page = path == "/"
                return respond(
                    "200 OK",
                    context.assets.open(if (page) "remote.html" else "remote.js").use {
                        it.readBytes()
                    },
                    if (page) "text/html" else "application/javascript"
                )
            }
            if (path !in setOf("/login", "/config", "/action", "/preview")) {
                throw LanError("404 Not Found", "not_found")
            }
            fun body(max: Int): JSONObject {
                if (header["origin"] !=
                    "http://$authority"
                ) {
                    throw LanError("403 Forbidden", "origin_mismatch")
                }
                if ("transfer-encoding" in header ||
                    header["content-type"]?.substringBefore(';')?.trim() != "application/json"
                ) {
                    throw LanError("415 Unsupported Media Type", "json_required")
                }
                val size = header["content-length"]?.toIntOrNull()
                    ?: throw LanError("411 Length Required", "length_required")
                if (size !in 1..max) throw LanError("413 Payload Too Large", "profile_too_large")
                val raw = ByteArray(size)
                var offset = 0
                while (offset < size) {
                    boundedRead()
                    val count = input.read(raw, offset, size - offset)
                    if (count < 0) throw IOException("EOF")
                    offset += count
                }
                return try {
                    JSONObject(String(raw, Charsets.UTF_8))
                } catch (_: org.json.JSONException) {
                    throw LanError("400 Bad Request", "invalid_json")
                }
            }
            if (path == "/login") {
                if (method != "POST") throw LanError("405 Method Not Allowed", "method_not_allowed")
                controller.requireAvailable(::valid)
                authenticatePin(socket.inetAddress, body(128).optString("pin"))
                val data = JSONObject().put("token", secret)
                return respond("200 OK", data.toString().toByteArray(Charsets.UTF_8))
            }
            val supplied = header["authorization"].orEmpty()
            if (!MessageDigest.isEqual("Bearer $secret".toByteArray(), supplied.toByteArray())) {
                throw LanError("401 Unauthorized", "session_closed")
            }
            val result = when {
                method == "GET" && path == "/preview" -> {
                    if (clock < nextPreview) throw LanError("429 Too Many Requests", "preview_rate")
                    nextPreview = clock + 2_000
                    return respond("200 OK", controller.preview(::valid), "image/jpeg")
                }

                method == "GET" && path == "/config" -> controller.snapshot(::valid)

                method == "PUT" && path == "/config" -> controller.save(body(512 * 1024), ::valid)

                method == "POST" && path == "/action" -> {
                    if (clock < nextAction) throw LanError("429 Too Many Requests", "action_rate")
                    val action = LanAction.parse(body(256))
                    nextAction = clock + 1_000
                    controller.action(action, ::valid)
                }

                else -> throw LanError("405 Method Not Allowed", "method_not_allowed")
            }
            respond("200 OK", result.toString().toByteArray(Charsets.UTF_8))
        } catch (error: LanError) {
            respond(
                error.status,
                JSONObject().put("error", error.code).toString().toByteArray(Charsets.UTF_8)
            )
        } catch (error: IOException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Local request failed (${error.javaClass.simpleName})")
            respond(
                "500 Internal Server Error",
                """{"error":"server_error"}""".toByteArray(Charsets.UTF_8)
            )
        }
    }

    private fun authenticatePin(address: InetAddress, candidate: String) {
        val ip = address.hostAddress.orEmpty()
        failures.entries.removeAll { clock - it.value.second >= TimeUnit.MINUTES.toMillis(5) }
        if (totalPinFailures >= 20 || (failures[ip]?.first ?: 0) >= 5) {
            throw LanError("429 Too Many Requests", "try_later")
        }
        if (!MessageDigest.isEqual(pin.toByteArray(), candidate.toByteArray())) {
            totalPinFailures++
            failures[ip] = ((failures[ip]?.first ?: 0) + 1) to clock
            throw LanError("401 Unauthorized", "invalid_code")
        }
        failures.remove(ip)
    }

    private fun valid() = !closed && clock < expiresAt

    override fun close() = close("requested")

    @Synchronized private fun close(reason: String) {
        if (closed) return
        closed = true
        listener?.let { Log.i(TAG, "Local server closed on port ${it.localPort} ($reason)") }
        runCatching { listener?.close() }
        runCatching { client?.close() }
        listener = null
    }

    companion object {
        const val DEFAULT_PORT = 18_765
        private const val TAG = "IOTKioskLAN"
        private val headerName = Regex("[a-z0-9!#$%&'*+.^_`|~-]+")
    }
}
