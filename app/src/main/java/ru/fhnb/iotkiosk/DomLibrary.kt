package ru.fhnb.iotkiosk

import android.content.SharedPreferences
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import ru.fhnb.iotkiosk.features.DisplayTile

internal class DomLibrary(private val prefs: SharedPreferences) {
    var config = runCatching {
        JSONObject(prefs.getString("dom", "{}")!!)
    }.getOrDefault(JSONObject())
        private set
    private val undo = ArrayDeque<String>()
    private val styleUndo = ArrayDeque<Pair<String, JSONObject?>>()
    private val styleDrafts = LinkedHashMap<String, Pair<String, Boolean>>()
    private var lastSave = 0L
    private val values = runCatching {
        JSONObject(prefs.getString("values", "{}")!!)
    }.getOrDefault(JSONObject())
    val rules get() = config.optJSONArray("rules") ?: JSONArray()
    val bindings get() = config.optJSONArray("bindings") ?: JSONArray()
    fun hasEnabledBindings(): Boolean {
        val list = bindings
        return (0 until list.length()).any {
            list.optJSONObject(it)?.optBoolean("enabled", true) ==
                true
        }
    }
    companion object {
        fun validate(new: JSONObject) {
            require(new.toString().length <= 128_000)
            ScopedCss.validate(new)
            for (key in listOf("rules", "bindings")) {
                if (!new.has(key)) continue
                val items = new.getJSONArray(key)
                require(items.length() <= 150)
                val seen = mutableSetOf<String>()
                for (index in 0 until items.length()) {
                    val row = items.getJSONObject(index)
                    require(row.getString("id").let { it.length in 1..96 && seen.add(it) })
                    val pattern = if (key ==
                        "rules"
                    ) {
                        row.getJSONObject("scope").getString("urlPattern")
                    } else {
                        row.getString("urlPattern")
                    }
                    require(pattern.startsWith("https://") && pattern.length <= 400)
                    val selectors = if (key ==
                        "rules"
                    ) {
                        listOf("selector")
                    } else {
                        listOf("container", "item", "label", "value")
                    }
                    for (field in selectors) require(row.getString(field).length in 1..500)
                }
            }
        }
    }
    fun replace(new: JSONObject) {
        validate(new)
        if (undo.size == 25) undo.removeFirst()
        undo.addLast(config.toString())
        commit(new)
    }
    private fun commit(value: JSONObject) {
        config = value
        prefs.edit().putString("dom", value.toString()).apply()
    }
    fun undo() = undo.removeLastOrNull()?.let {
        commit(JSONObject(it))
        true
    } ?: false

    fun replaceCustomStyle(host: String, css: String, enabled: Boolean) {
        val previous = config.optJSONObject(ScopedCss.KEY)?.optJSONObject(host)
        val next = if (css.isBlank()) null else JSONObject().put("css", css).put("enabled", enabled)
        if (previous?.toString() == next?.toString()) return
        val copy = withStyle(host, next)
        validate(copy)
        if (styleUndo.size == 20) styleUndo.removeFirst()
        styleUndo.addLast(host to previous)
        commit(copy)
    }

    fun styleDraft(host: String?) = host?.let(styleDrafts::get)

    fun storeStyleDraft(host: String?, css: String, enabled: Boolean) {
        if (host == null) return
        if (host !in styleDrafts && styleDrafts.size >= 16) {
            styleDrafts.remove(styleDrafts.keys.first())
        }
        styleDrafts[host] = css to enabled
    }

    fun clearStyleDraft(host: String?) {
        if (host != null) styleDrafts.remove(host)
    }

    fun undoCustomStyle(host: String): Boolean {
        val index = styleUndo.indexOfLast { it.first == host }
        if (index < 0) return false
        val copy = withStyle(host, styleUndo[index].second)
        validate(copy)
        styleUndo.removeAt(index)
        commit(copy)
        return true
    }

    private fun withStyle(host: String, style: JSONObject?): JSONObject {
        val next = JSONObject(config.toString())
        val entries = next.optJSONObject(ScopedCss.KEY) ?: JSONObject()
        if (style == null) entries.remove(host) else entries.put(host, style)
        return next.put(ScopedCss.KEY, entries)
    }
    fun add(selection: JSONObject, url: String, bind: Boolean) {
        val scope = origin(url) + java.net.URI(url).rawPath.orEmpty().ifEmpty { "/" } + "*"
        val next = JSONObject(config.toString())
        val item = if (bind) {
            JSONObject(selection.getJSONObject("bindingSuggestion").toString())
                .put("urlPattern", scope).put("refreshSec", 60).put("maxItems", 12)
        } else {
            val candidates = selection.getJSONArray("selectors")
            val alternatives = JSONArray()
            for (index in 1 until minOf(
                8,
                candidates.length()
            )) {
                alternatives.put(candidates.getJSONObject(index).getString("selector"))
            }
            JSONObject().put(
                "selector",
                candidates.getJSONObject(0).getString("selector")
            ).put("selectorAlternatives", alternatives)
                .put("action", "hide").put("scope", JSONObject().put("urlPattern", scope))
        }
        val name = if (bind) "bindings" else "rules"
        val items = next.optJSONArray(name) ?: JSONArray()
        items.put(item.put("id", UUID.randomUUID().toString()).put("enabled", true))
        next.put(name, items)
        replace(next)
    }
    fun observe(event: JSONObject) {
        val batch = event.optJSONArray("bindings") ?: return
        val ids = (0 until bindings.length()).map {
            bindings.getJSONObject(it).optString("id")
        }.toSet()
        for (i in 0 until batch.length()) {
            val item = batch.getJSONObject(i)
            val id = item.optString("id")
            if (id in ids && !(item.optBoolean("stale") && values.has(id))) {
                values.put(id, item)
            }
        }
        val now = System.currentTimeMillis()
        if (now - lastSave >= 60_000 && values.length() <= 150) {
            val json = values.toString()
            if (json.length <= 128_000 &&
                prefs.getString("values", "") != json
            ) {
                prefs.edit().putString("values", json).apply()
            }
            lastSave = now
        }
    }
    fun tiles(): List<DisplayTile> = buildList {
        for (index in 0 until bindings.length()) {
            val id = bindings.getJSONObject(index).optString("id")
            val rows = values.optJSONObject(id)?.optJSONArray("values") ?: continue
            for (i in 0 until minOf(12, rows.length())) {
                val row = rows.getJSONObject(i)
                val reading = sensorReadings(row.optString("value") + row.optString("unit"))
                add(
                    DisplayTile(
                        row.optString("label").take(100),
                        reading.text,
                        row.optLong("ts") * 1000,
                        id,
                        reading.columns
                    )
                )
                if (size >= 24) return@buildList
            }
        }
    }
}
