package ru.fhnb.iotkiosk

import org.json.JSONObject

/** A deliberately bounded CSS grammar with no resource-bearing declarations or at-rules. */
internal object ScopedCss {
    const val MAX_LENGTH = 6000
    const val KEY = "customStyles"
    private val properties = (
        "display position top right bottom left inset z-index visibility opacity " +
            "color background-color color-scheme font-family font-size " +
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
    private val declarationValue = Regex("""[A-Za-z0-9 #.,%()+*/!_\t\r\n-]+""")
    private val functionName = Regex("""([A-Za-z-]+)[ \t\r\n]*\(""")
    private val important = Regex("""\s*!\s*important\s*$""", RegexOption.IGNORE_CASE)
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
                    val rawValue = raw.substringAfter(':', "").trim()
                    val value = important.replace(rawValue, "").trimEnd()
                    require(property in properties) { "Unsupported property: $property" }
                    require(
                        value.length in 1..256 && '!' !in value &&
                            declarationValue.matches(value)
                    ) {
                        "Invalid CSS value"
                    }
                    val calls = functionName.findAll(value).map {
                        it.groupValues[1].lowercase(java.util.Locale.ROOT)
                    }.toList()
                    require(
                        calls.all { it in functions } &&
                            value.count { it == '(' } == calls.size && balanced(value)
                    ) { "Unsupported CSS function" }
                    append("  ").append(property).append(": ").append(value)
                    if (value != rawValue) append(" !important")
                    append(";\n")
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
