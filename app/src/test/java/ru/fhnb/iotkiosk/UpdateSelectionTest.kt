package ru.fhnb.iotkiosk

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class UpdateSelectionTest {
    private fun asset(flavor: String, abi: String): JSONObject = JSONObject()
        .put("file", "$flavor-$abi.apk")
        .put("flavor", flavor)
        .put("abi", abi)
        .put("sha256", "9f".repeat(32))
        .put("size", 128)

    private fun manifest(vararg assets: JSONObject): JSONObject = JSONObject()
        .put("schema", 1)
        .put("channel", "stable")
        .put("versionName", "0.1.0.10")
        .put("versionCode", 10010)
        .put("signerSha256", "9A:".repeat(31) + "9A")
        .put("assets", JSONArray(assets.toList()))

    private val binaries =
        listOf(
            "webview-arm64-v8a.apk",
            "webview-armeabi-v7a.apk",
            "webview-universal.apk",
            "gecko-arm64-v8a.apk"
        )
            .associateWith { "https://github.com/example/server/releases/download/v1/$it" }

    @Test
    fun prefersDeviceAbiOrderWithinInstalledFlavor() {
        val offered =
            manifest(
                asset("webview", "universal"),
                asset("gecko", "arm64-v8a"),
                asset("webview", "armeabi-v7a"),
                asset("webview", "arm64-v8a")
            )
        val selected = Updates.select(
            offered,
            "webview",
            listOf("arm64-v8a", "armeabi-v7a"),
            binaries
        )
        assertEquals("webview-arm64-v8a.apk", selected.asset.file)
        assertEquals(binaries.getValue(selected.asset.file), selected.asset.link)
        assertEquals(10010L, selected.code)
    }

    @Test
    fun fallsBackToUniversalButNeverCrossesFlavorBoundary() {
        val offered = manifest(asset("webview", "universal"), asset("gecko", "arm64-v8a"))
        assertEquals(
            "webview-universal.apk",
            Updates.select(offered, "webview", listOf("x86_64"), binaries).asset.file
        )
        assertThrows(IllegalStateException::class.java) {
            Updates.select(offered, "gecko", listOf("x86_64"), binaries)
        }
    }

    @Test
    fun rejectsMalformedChecksumOversizePayloadAndNonstableRelease() {
        val apk = asset("webview", "universal")
        val metadata = manifest(apk)
        fun select() = Updates.select(metadata, "webview", emptyList(), binaries)
        apk.put("sha256", "unsigned")
        assertThrows(IllegalArgumentException::class.java) { select() }
        apk.put("sha256", "01".repeat(32)).put("size", 384L * 1024 * 1024 + 1)
        assertThrows(IllegalArgumentException::class.java) { select() }
        apk.put("size", 123)
        metadata.put("channel", "beta")
        assertThrows(IllegalArgumentException::class.java) { select() }
    }
}
