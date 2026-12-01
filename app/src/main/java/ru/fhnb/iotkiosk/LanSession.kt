package ru.fhnb.iotkiosk

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509KeyManager
import javax.security.auth.x500.X500Principal
import org.json.JSONObject

/** One local administration session. Closing the control screen's activity revokes its token. */
internal class LanSession(private val context: Context, private val controller: LanController) :
    AutoCloseable {
    @Volatile private var listener: SSLServerSocket? = null

    @Volatile private var client: Socket? = null

    @Volatile private var closed = false

    @Volatile private var expiresAt = 0L
    private var nextAction = 0L
    private val secret = Base64.encodeToString(
        ByteArray(24).also { SecureRandom().nextBytes(it) },
        Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
    )
    private val failures = mutableMapOf<String, Pair<Int, Long>>()
    private val clock get() = android.os.SystemClock.elapsedRealtime()

    // This thread owns the server socket and records failures before its final cleanup.
    @Suppress("TooGenericExceptionCaught")
    fun open(port: Int = 8080): String {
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
        val alias = "iotkiosk.lan.tls"
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!keys.containsAlias(alias)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").apply {
                initialize(
                    KeyGenParameterSpec.Builder(
                        alias,
                        KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
                    )
                        .setKeySize(
                            2048
                        ).setDigests(
                            KeyProperties.DIGEST_SHA256,
                            KeyProperties.DIGEST_SHA384,
                            KeyProperties.DIGEST_SHA512
                        )
                        .setSignaturePaddings(
                            KeyProperties.SIGNATURE_PADDING_RSA_PKCS1,
                            KeyProperties.SIGNATURE_PADDING_RSA_PSS
                        )
                        .setCertificateSubject(X500Principal("CN=IOT Kiosk")).build()
                )
            }.generateKeyPair()
        }
        val privateKey = keys.getKey(alias, null) as PrivateKey
        val chain = keys.getCertificateChain(alias).map { it as X509Certificate }.toTypedArray()
        val manager = object : X509KeyManager {
            override fun getClientAliases(
                keyType: String?,
                issuers: Array<out Principal>?
            ): Array<String>? = null
            override fun chooseClientAlias(
                keyType: Array<out String>?,
                issuers: Array<out Principal>?,
                socket: Socket?
            ): String? = null
            override fun getServerAliases(
                keyType: String?,
                issuers: Array<out Principal>?
            ): Array<String>? = if (keyType == "RSA") arrayOf(alias) else null
            override fun chooseServerAlias(
                keyType: String?,
                issuers: Array<out Principal>?,
                socket: Socket?
            ): String? = if (keyType == "RSA") alias else null
            override fun getCertificateChain(requested: String?): Array<X509Certificate>? =
                if (requested == alias) chain.clone() else null
            override fun getPrivateKey(requested: String?): PrivateKey? = if (requested ==
                alias
            ) {
                privateKey
            } else {
                null
            }
        }
        val ssl = SSLContext.getInstance("TLS").apply { init(arrayOf(manager), null, null) }
        val server = ssl.serverSocketFactory.createServerSocket(
            port,
            4,
            link.address
        ) as SSLServerSocket
        server.enabledProtocols =
            server.supportedProtocols.filter { it in setOf("TLSv1.2", "TLSv1.3") }.toTypedArray()
        server.soTimeout = 1_000
        synchronized(this) {
            if (closed || listener != null) {
                server.close()
                error("Session closed")
            }
            expiresAt = clock + TimeUnit.MINUTES.toMillis(15)
            listener = server
        }
        val authority = "${link.address.hostAddress}:$port"
        Thread({
            try {
                while (valid()) {
                    val socket = try {
                        server.accept() as SSLSocket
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
                                it.startHandshake()
                                handle(it, authority)
                            }
                        } catch (_: IOException) {
                            // A peer can drop a TLS connection at any time.
                        } finally {
                            client = null
                        }
                    }
                }
            } catch (error: Exception) {
                if (!closed) Log.w(TAG, "Local server stopped", error)
            } finally {
                close()
            }
        }, "panel-local-settings").apply { isDaemon = true }.start()
        val cert = MessageDigest.getInstance(
            "SHA-256"
        ).digest(keys.getCertificate(alias).encoded).hex()
        return listOf("https://$authority/", "", secret, "", "SHA-256", cert).joinToString("\n")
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
                append("Content-Type: $type; charset=utf-8\r\n")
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
                header["origin"]?.let { it != "https://$authority" } == true ||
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
            if (path !in setOf("/config", "/action")) throw LanError("404 Not Found", "not_found")
            authenticate(socket.inetAddress, header["authorization"])
            fun body(max: Int): JSONObject {
                if (header["origin"] !=
                    "https://$authority"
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
            val result = when {
                method == "GET" && path == "/config" -> controller.snapshot(::valid)

                method == "PUT" && path == "/config" -> controller.save(body(512 * 1024), ::valid)

                method == "POST" && path == "/action" -> {
                    if (clock < nextAction) throw LanError("429 Too Many Requests", "action_rate")
                    val action = LanAction.parse(body(256).optString("action"))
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

    private fun authenticate(address: InetAddress, header: String?) {
        val ip = address.hostAddress.orEmpty()
        failures.entries.removeAll { clock - it.value.second >= TimeUnit.MINUTES.toMillis(5) }
        if ((failures[ip]?.first ?: 0) >= 5) throw LanError("429 Too Many Requests", "try_later")
        if (!MessageDigest.isEqual(
                "Bearer $secret".toByteArray(),
                header.orEmpty().toByteArray()
            )
        ) {
            if (failures.size >= 128 &&
                ip !in failures
            ) {
                throw LanError("429 Too Many Requests", "try_later")
            }
            failures[ip] = ((failures[ip]?.first ?: 0) + 1) to clock
            throw LanError("401 Unauthorized", "invalid_code")
        }
        failures.remove(ip)
    }

    private fun valid() = !closed && clock < expiresAt

    @Synchronized override fun close() {
        closed = true
        runCatching { listener?.close() }
        runCatching { client?.close() }
        listener = null
    }

    private companion object {
        const val TAG = "IOTKioskLAN"
        val headerName = Regex("[a-z0-9!#$%&'*+.^_`|~-]+")
    }
}
