package ru.fhnb.iotkiosk

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** A deliberately bounded CSS grammar with no resource-bearing declarations or at-rules. */
internal object ScopedCss {
    const val MAX_LENGTH = 6000
    const val KEY = "customStyles"
    private val properties = (
        "display visibility opacity color background-color color-scheme font-family font-size " +
            "font-weight font-style line-height letter-spacing text-align text-decoration " +
            "text-transform white-space word-break overflow-wrap text-overflow " +
            "width height min-width max-width min-height max-height aspect-ratio box-sizing " +
            "margin margin-top margin-right margin-bottom margin-left padding padding-top " +
            "padding-right padding-bottom padding-left gap row-gap column-gap overflow " +
            "overflow-x overflow-y border border-width border-style border-color border-radius " +
            "outline outline-color outline-style outline-width box-shadow flex flex-direction " +
            "flex-wrap flex-grow flex-shrink flex-basis order align-items align-content " +
            "align-self justify-items justify-content justify-self grid grid-template-columns " +
            "grid-template-rows grid-auto-columns grid-auto-rows grid-auto-flow grid-column " +
            "grid-row place-items place-content object-fit object-position pointer-events"
        ).split(' ').toSet()
    private val functions =
        "rgb rgba hsl hsla calc min max clamp repeat minmax fit-content".split(' ')
    private val declarationValue = Regex("[A-Za-z0-9 #.,%()+*/!_\t\r\n-]+")
    private val functionName = Regex("([A-Za-z-]+)[ \t\r\n]*\\(")
    private val nonSelectorChars = setOf('@', '\\', ';', '{', '}', '<', '|')

    fun validate(config: JSONObject) {
        if (!config.has(KEY)) return
        val entries = config.getJSONObject(KEY)
        require(entries.length() <= 16) { "Too many style origins" }
        for (host in entries.keys()) {
            require(origin(host) == host) { "Expected exact HTTPS origin" }
            val entry = entries.getJSONObject(host)
            require(entry.get("enabled") is Boolean)
            normalize(entry.getString("css"))
        }
    }

    fun normalize(input: String): String {
        require(input.length <= MAX_LENGTH) { "CSS exceeds $MAX_LENGTH characters" }
        require(input.none { it == '\\' || it == '@' || (it.code < 32 && !it.isWhitespace()) })
        require("/*" !in input && "*/" !in input) { "Remove CSS comments" }
        var cursor = 0
        var count = 0
        return buildString {
            while (cursor < input.length) {
                if (input.substring(cursor).isBlank()) break
                val open = input.indexOf('{', cursor)
                require(open > cursor) { "Expected selector and opening brace" }
                val close = input.indexOf('}', open)
                require(close > open) { "Missing closing brace" }
                val selector = input.substring(cursor, open).trim()
                require(
                    selector.length in 1..240 && "::" !in selector &&
                        selector.none { it in nonSelectorChars }
                ) { "Invalid selector" }
                val declarations = input.substring(open + 1, close).split(';').map(String::trim)
                    .filter(String::isNotBlank)
                require(declarations.size in 1..32 && ++count <= 40) { "Too many declarations" }
                append(selector).append(" {\n")
                for (raw in declarations) {
                    val property = raw.substringBefore(':').trim().lowercase(java.util.Locale.ROOT)
                    val value = raw.substringAfter(':', "").trim()
                    require(property in properties) { "Unsupported property: $property" }
                    require(value.length in 1..256 && declarationValue.matches(value)) {
                        "Invalid CSS value"
                    }
                    val calls = functionName.findAll(value).map {
                        it.groupValues[1].lowercase(java.util.Locale.ROOT)
                    }.toList()
                    require(
                        calls.all { it in functions } &&
                            value.count { it == '(' } == calls.size && balanced(value)
                    ) { "Unsupported CSS function" }
                    append("  ").append(property).append(": ").append(value).append(";\n")
                }
                append("}\n")
                cursor = close + 1
            }
        }.trimEnd().also { require(it.length <= MAX_LENGTH) }
    }

    private fun balanced(value: String): Boolean {
        var depth = 0
        for (token in value) {
            if (token == '(') depth++
            if (token == ')' && --depth < 0) return false
        }
        return depth == 0
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomStyles(a: LauncherActivity) {
    val page = a.engine?.currentUrl
    val host = page?.let { runCatching { origin(it) }.getOrNull() }
    val entry = host?.let { a.dom.config.optJSONObject(ScopedCss.KEY)?.optJSONObject(it) }
    val draft = a.dom.styleDraft(host)
    var css by rememberSaveable(host) {
        mutableStateOf(draft?.first ?: entry?.optString("css").orEmpty())
    }
    var enabled by rememberSaveable(host) {
        mutableStateOf(draft?.second ?: entry?.optBoolean("enabled") ?: true)
    }
    var error by rememberSaveable(host) { mutableStateOf("") }
    val engine = a.engine
    val available = host != null && engine?.customStylesAvailable() == true
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(a.t("CSS страницы", "Page CSS"), style = MaterialTheme.typography.titleMedium)
        Text(
            host ?: a.t("Откройте доверенную HTTPS-страницу", "Open a trusted HTTPS page"),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!available) {
            Text(
                if (BuildConfig.FLAVOR == "gecko") {
                    a.t(
                        "Инструменты Gecko доступны на поддерживаемых доменах Яндекса",
                        "Gecko page tools are available on supported Yandex domains"
                    )
                } else {
                    a.t(
                        "Дождитесь загрузки страницы с доступными DOM-инструментами",
                        "Wait for a page with DOM tools to finish loading"
                    )
                },
                style = MaterialTheme.typography.bodySmall
            )
        }
        OutlinedTextField(
            value = css,
            onValueChange = {
                css = it.take(ScopedCss.MAX_LENGTH)
                a.dom.storeStyleDraft(host, css, enabled)
                error = ""
            },
            label = { Text(a.t("Селекторы и объявления CSS", "CSS selectors and declarations")) },
            placeholder = { Text(".card { padding: 8px; }") },
            modifier = Modifier.fillMaxWidth(),
            textStyle = TextStyle(fontFamily = FontFamily.Monospace),
            minLines = 4,
            maxLines = 10,
            isError = error.isNotEmpty(),
            supportingText = {
                Text(
                    error.ifEmpty {
                        a.t(
                            "Цвета, размеры и раскладка. Сетевые ресурсы и @-правила отключены",
                            "Colors, sizing and layout. Network resources and at-rules are disabled"
                        )
                    }
                )
            }
        )
        Toggle(a.t("Применять на этом сайте", "Apply on this site"), enabled) {
            enabled = it
            a.dom.storeStyleDraft(host, css, it)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = available || (entry != null && !enabled), onClick = {
                runCatching {
                    val value = ScopedCss.normalize(css)
                    a.dom.replaceCustomStyle(checkNotNull(host), value, enabled)
                    a.dom.clearStyleDraft(host)
                    engine?.configureDom(a.dom.config)
                    css = value
                    error = ""
                }.onFailure { error = a.t("Проверьте правила CSS", it.message.orEmpty()) }
            }) { Text(a.t("Сохранить CSS", "Save CSS")) }
            OutlinedButton(enabled = available, onClick = {
                runCatching {
                    val preview = JSONObject().put("type", "cssPreview")
                        .put("origin", host).put("css", ScopedCss.normalize(css))
                    check(engine?.sendDomCommand(preview) == true)
                    a.show(Page.WEB)
                }.onFailure {
                    error = a.t("Предпросмотр недоступен. Проверьте CSS", it.message.orEmpty())
                }
            }) { Text(a.t("Предпросмотр", "Preview")) }
            TextButton(enabled = host != null, onClick = {
                engine?.sendDomCommand(JSONObject().put("type", "cssCancel"))
                a.dom.clearStyleDraft(host)
                css = entry?.optString("css").orEmpty()
                enabled = entry?.optBoolean("enabled") ?: true
                error = ""
            }) { Text(a.t("Отменить правки", "Discard edits")) }
            TextButton(enabled = host != null, onClick = {
                if (host != null && a.dom.undoCustomStyle(host)) {
                    a.dom.clearStyleDraft(host)
                    engine?.configureDom(a.dom.config)
                    val previous = a.dom.config.optJSONObject(ScopedCss.KEY)?.optJSONObject(host)
                    css = previous?.optString("css").orEmpty()
                    enabled = previous?.optBoolean("enabled") ?: true
                    error = ""
                }
            }) { Text(a.t("Отменить сохранение", "Undo save")) }
        }
    }
}
