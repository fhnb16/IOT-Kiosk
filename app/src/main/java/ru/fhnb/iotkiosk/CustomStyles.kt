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
                }.onFailure { error = cssError(a, it) }
            }) { Text(a.t("Сохранить CSS", "Save CSS")) }
            OutlinedButton(enabled = available, onClick = {
                runCatching {
                    val preview = JSONObject().put("type", "cssPreview")
                        .put("origin", host).put("css", ScopedCss.normalize(css))
                    check(engine?.sendDomCommand(preview) == true) {
                        "Preview channel unavailable"
                    }
                    a.show(Page.WEB)
                }.onFailure {
                    error = cssError(a, it)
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

private fun cssError(a: LauncherActivity, error: Throwable): String {
    val message = error.message.orEmpty()
    return when {
        message.startsWith("Unsupported property: ") ->
            a.t("Свойство не поддерживается", "Unsupported property") +
                " · " + message.substringAfter(": ").take(64)

        message == "Unsupported CSS function" ->
            a.t("Функция CSS не поддерживается", message)

        message == "Invalid CSS value" ->
            a.t("Проверьте значение и запись !important", "Check the value and !important syntax")

        message == "Preview channel unavailable" ->
            a.t("Связь со страницей потеряна. Откройте страницу снова", message)

        else -> a.t("Проверьте скобки и селектор", message.ifEmpty { "Check braces and selector" })
    }
}
