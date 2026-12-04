package ru.fhnb.iotkiosk

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import ru.fhnb.iotkiosk.features.DisplayProfile

internal sealed interface LanAction {
    data object Reload : LanAction
    data object Saver : LanAction
    data object Black : LanAction
    data object Wake : LanAction
    data class Volume(val level: Int) : LanAction

    companion object {
        fun parse(body: JSONObject): LanAction = when (body.optString("action")) {
            "reload" -> Reload

            "saver" -> Saver

            "black" -> Black

            "wake" -> Wake

            "volume" -> {
                val level = body.opt("level") as? Int
                if (level == null || level < 0) throw LanError("400 Bad Request", "invalid_level")
                Volume(level)
            }

            else -> throw LanError("400 Bad Request", "unknown_action")
        }
    }
}

internal class LanError(val status: String, val code: String, cause: Throwable? = null) :
    Exception(code, cause)

internal class LanController(
    private val read: () -> JSONObject,
    private val write: (Profile) -> Unit,
    private val command: (LanAction) -> Unit,
    private val volume: () -> JSONObject?,
    private val colors: () -> JSONObject,
    private val capture: suspend () -> Bitmap?,
    private val available: () -> Boolean
) {
    data class Profile(
        val options: Options,
        val dom: JSONObject?,
        val display: JSONObject?,
        val pageRetry: Boolean?
    )

    private val main = Handler(Looper.getMainLooper())

    fun snapshot(valid: () -> Boolean): JSONObject = onPanel(valid) {
        envelope(transferable(read())).put("volume", volume()).put("colors", colors())
    }

    fun requireAvailable(valid: () -> Boolean) = onPanel(valid) { Unit }

    // Called on the socket thread. Only the renderer readback runs on the main thread.
    fun preview(valid: () -> Boolean): ByteArray {
        val bitmap = runBlocking {
            withTimeoutOrNull(3_000) {
                withContext(Dispatchers.Main.immediate) {
                    if (valid() && available()) capture() else null
                }
            }
        } ?: throw LanError("409 Conflict", "preview_unavailable")
        try {
            val output = ByteArrayOutputStream()
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 82, output)) {
                throw LanError("409 Conflict", "preview_unavailable")
            }
            if (!valid()) throw LanError("403 Forbidden", "session_closed")
            return output.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    fun save(request: JSONObject, valid: () -> Boolean): JSONObject {
        val data =
            request.optJSONObject("profile") ?: throw LanError("400 Bad Request", "invalid_profile")
        val incoming = try {
            parseProfile(transferable(data))
        } catch (_: IllegalArgumentException) {
            throw LanError("400 Bad Request", "invalid_profile")
        } catch (_: IllegalStateException) {
            throw LanError("400 Bad Request", "invalid_profile")
        } catch (_: org.json.JSONException) {
            throw LanError("400 Bad Request", "invalid_profile")
        } catch (_: java.time.DateTimeException) {
            throw LanError("400 Bad Request", "invalid_profile")
        } catch (_: java.net.URISyntaxException) {
            throw LanError("400 Bad Request", "invalid_profile")
        }
        return onPanel(valid) {
            if (request.optString("revision") != revision(transferable(read()))) {
                throw LanError("409 Conflict", "profile_changed")
            }
            write(incoming)
            envelope(transferable(read())).put("colors", colors())
        }
    }

    fun action(action: LanAction, valid: () -> Boolean): JSONObject = onPanel(valid) {
        command(action)
        JSONObject().put("ok", true).put("volume", volume())
    }

    private fun <T> onPanel(valid: () -> Boolean, work: () -> T): T {
        val task = FutureTask {
            if (!valid()) throw LanError("403 Forbidden", "session_closed")
            if (!available()) throw LanError("503 Service Unavailable", "panel_unavailable")
            work()
        }
        if (!main.post(task)) throw LanError("503 Service Unavailable", "panel_unavailable")
        return try {
            task.get(3, TimeUnit.SECONDS)
        } catch (error: TimeoutException) {
            task.cancel(false)
            throw LanError("503 Service Unavailable", "panel_busy", error)
        } catch (error: ExecutionException) {
            when (val cause = error.cause) {
                is LanError -> throw LanError(cause.status, cause.code, error)

                is IllegalStateException -> throw LanError(
                    "409 Conflict",
                    "action_unavailable",
                    error
                )

                else -> throw error
            }
        }
    }

    companion object {
        private val actions = setOf("hide", "remove", "collapse", "dim", "blur", "noClick")

        fun transferable(profile: JSONObject): JSONObject = JSONObject(profile.toString()).apply {
            val dom = optJSONObject("dom") ?: return@apply
            dom.remove("lastValues")
            val bindings = dom.optJSONArray("bindings") ?: return@apply
            for (index in 0 until bindings.length()) {
                bindings.optJSONObject(
                    index
                )?.remove("lastValues")
            }
        }

        fun parseProfile(data: JSONObject): Profile {
            val options = Options.parse(data)
            val dom = data.optJSONObject("dom")
            require(!data.has("dom") || dom != null) { "dom" }
            val display = data.optJSONObject("display")
            require(!data.has("display") || display != null) { "display" }
            dom?.let(::validateDom)
            display?.let(DisplayProfile::validate)
            val retry = data.opt("pageRetry")
            require(retry == null || retry is Boolean) { "pageRetry" }
            return Profile(options, dom, display, retry as? Boolean)
        }

        private fun validateDom(dom: JSONObject) {
            require(dom.toString().length <= 128_000) { "dom" }
            ScopedCss.validate(dom)
            for (key in listOf("enabled", "showHidden", "dark")) {
                if (dom.has(key)) require(dom.get(key) is Boolean) { key }
            }
            if (dom.has(
                    "unstableClasses"
                )
            ) {
                validateStrings(dom.getJSONArray("unstableClasses"), 10, 59)
            }
            for (collection in listOf("rules", "bindings")) {
                if (!dom.has(collection)) continue
                val items = dom.getJSONArray(collection)
                require(items.length() <= if (collection == "rules") 100 else 20) { collection }
                val ids = HashSet<String>()
                for (index in 0 until items.length()) {
                    val item = items.getJSONObject(index)
                    val id = item.getString("id")
                    require(id.length in 1..100 && ids.add(id)) { "id" }
                    if (item.has("enabled")) require(item.get("enabled") is Boolean) { "enabled" }
                    if (collection == "rules") {
                        require(item.getString("action") in actions) { "action" }
                        require(item.optString("mode", "css") in setOf("css", "jsText")) { "mode" }
                        scope(item.getJSONObject("scope").getString("urlPattern"))
                        selector(item.getString("selector"))
                        if (item.has("selectorAlternatives")) {
                            val alternatives = item.getJSONArray("selectorAlternatives")
                            require(alternatives.length() <= 8) { "selectorAlternatives" }
                            for (alternative in 0 until alternatives.length()) {
                                selector(
                                    alternatives.getString(alternative)
                                )
                            }
                        }
                        if (item.optString("mode") ==
                            "jsText"
                        ) {
                            require(item.optString("text").length in 1..200) { "text" }
                        }
                    } else {
                        scope(item.getString("urlPattern"))
                        for (key in listOf(
                            "container",
                            "item",
                            "label",
                            "value"
                        )) {
                            selector(item.getString(key))
                        }
                        require(item.optInt("refreshSec", 60) in 10..3600) { "refreshSec" }
                        require(item.optInt("maxItems", 12) in 1..20) { "maxItems" }
                        require(item.optString("name").length <= 120) { "name" }
                    }
                }
            }
        }

        private fun scope(value: String) {
            require(value.length in 1..400)
            httpsAddress(value)
        }

        private fun selector(value: String) {
            require(
                value.length in 1..500 && value.none {
                    it in "{};" || it.code < 32
                }
            ) { "selector" }
        }

        private fun validateStrings(values: JSONArray, count: Int, length: Int) {
            require(values.length() <= count)
            for (index in 0 until values.length()) require(values.getString(index).length <= length)
        }

        private fun revision(profile: JSONObject): String = MessageDigest.getInstance(
            "SHA-256"
        ).digest(profile.toString().toByteArray(Charsets.UTF_8)).hex()

        private fun envelope(profile: JSONObject): JSONObject = JSONObject()
            .put("revision", revision(profile))
            .put("profile", profile)
    }
}
