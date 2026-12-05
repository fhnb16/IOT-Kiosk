package ru.fhnb.iotkiosk

import android.app.ActivityManager
import android.app.Application
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.UserManager
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.URI
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject
import ru.fhnb.iotkiosk.features.NavigationBridge
import ru.fhnb.iotkiosk.features.panelPrefs

internal const val START_URL = "https://yandex.ru/iot"

internal fun httpsAddress(value: String): String {
    val url = URI(value.trim())
    require(
        value.length <= 2048 && url.scheme.equals("https", true) && !url.host.isNullOrBlank() &&
            url.userInfo == null && url.port in -1..65535 && url.port != 0
    ) { "HTTPS URL" }
    return url.toASCIIString()
}

internal fun origin(url: String): String {
    val uri = URI(httpsAddress(url))
    return "https://${uri.host.lowercase()}" +
        if (uri.port > 0 && uri.port != 443) ":${uri.port}" else ""
}

internal data class Options(
    val url: String = START_URL,
    val theme: String = "dark",
    val locale: String = "ru",
    val orientation: String = "auto",
    val zoom: Int = 100,
    val scale: Int = 100,
    val brightness: Int = 70,
    val shortcuts: List<String> = emptyList(),
    val shortcutTitles: Map<String, String> = emptyMap(),
    val gestures: Boolean = true,
    val immersive: Boolean = true,
    val uaMode: String = "android",
    val customUa: String = "",
    val accentMode: String = "panel",
    val accentColor: String = "#319477",
    val pageScale: Int = 100
) {
    val userAgent get() = when (uaMode) {
        "desktop", "tablet" -> uaMode
        "custom" -> customUa
        else -> null
    }
    fun json(): JSONObject = JSONObject().put("schema", 1)
        .put(
            "kiosk",
            JSONObject().put("url", url).put("tabs", JSONArray(shortcuts)).put("textZoom", zoom)
                .put(
                    "tabTitles",
                    JSONObject().apply {
                        shortcutTitles.forEach { (address, title) -> put(address, title) }
                    }
                ).put("ua", uaMode).put("customUa", customUa).put("pageScale", pageScale)
        )
        .put("screen", JSONObject().put("brightness", brightness).put("orientation", orientation))
        .put("gestures", JSONObject().put("enabled", gestures).put("immersive", immersive))
        .put(
            "theme",
            JSONObject().put("mode", theme).put("accentMode", accentMode)
                .put("accentColor", accentColor).put("locale", locale).put(
                    "fontScale",
                    scale / 100.0
                )
        )

    companion object {
        fun parse(source: JSONObject): Options {
            require(source.getInt("schema") == 1) { "schema" }
            val kiosk = source.getJSONObject("kiosk")
            val screen = source.optJSONObject("screen") ?: JSONObject()
            val style = source.optJSONObject("theme") ?: JSONObject()
            val nav = source.optJSONObject("gestures") ?: JSONObject()
            val tabs = kiosk.optJSONArray("tabs") ?: JSONArray()
            require(tabs.length() <= 16)
            val shortcuts = (0 until tabs.length())
                .map { httpsAddress(tabs.getString(it)) }.distinct()
            val titleJson = kiosk.optJSONObject("tabTitles")
            val shortcutTitles = shortcuts.mapNotNull { address ->
                val title = if (titleJson == null || titleJson.isNull(address)) {
                    null
                } else {
                    titleJson.optString(address).trim().take(120)
                }
                if (title.isNullOrBlank()) null else address to title
            }.toMap()
            return Options(
                httpsAddress(kiosk.getString("url")),
                style.optString("mode", "dark").also {
                    require(it in listOf("dark", "light", "system", "amoled"))
                },
                style.optString("locale", "ru").also { require(it in listOf("ru", "en")) },
                screen.optString("orientation", "auto").also {
                    require(it in listOf("auto", "portrait", "landscape"))
                },
                kiosk.optInt("textZoom", 100).coerceIn(TEXT_ZOOM),
                (style.optDouble("fontScale", 1.0) * 100).roundToInt().coerceIn(80, 160),
                screen.optInt("brightness", 70).coerceIn(1, 100),
                shortcuts,
                shortcutTitles,
                nav.optBoolean("enabled", true), nav.optBoolean("immersive", true),
                kiosk.optString("ua", "android").also {
                    require(it in listOf("android", "tablet", "desktop", "custom"))
                },
                kiosk.optString("customUa", "").also {
                    require(it.length <= 512 && it.all { c -> c.code in 32..126 })
                    if (kiosk.optString("ua") == "custom") require(it.isNotBlank())
                },
                style.optString("accentMode", "panel").also {
                    require(it in listOf("panel", "system", "custom"))
                },
                style.optString("accentColor", "#319477").also {
                    require(it.matches(Regex("#[0-9a-fA-F]{6}"))) { "accentColor" }
                },
                kiosk.optInt("pageScale", 100).coerceIn(PAGE_SCALE)
            )
        }

        /** Text size of the page, percent. */
        val TEXT_ZOOM = 30..200

        /** Layout scale of the page, percent: below 100 the page lays out wider and smaller. */
        val PAGE_SCALE = 30..100
        fun read(prefs: SharedPreferences) = runCatching {
            parse(JSONObject(prefs.getString("config", "{}")!!))
        }.getOrDefault(Options())
    }
}

internal class Pin(private val prefs: SharedPreferences) {
    val configured get() = prefs.contains("pinVerifier")
    private fun key(): SecretKey {
        val alias = "panel.pin"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(
                        KeyProperties.BLOCK_MODE_GCM
                    ).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
            )
        }.generateKey()
    }
    private fun derive(value: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(value.toCharArray(), salt, 120_000, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
    fun set(value: String) {
        require(value.matches(Regex("[0-9]{4,12}")))
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key())
        }
        val blob = cipher.iv + cipher.doFinal(salt + derive(value, salt))
        check(
            prefs.edit().putString(
                "pinVerifier",
                Base64.encodeToString(blob, Base64.NO_WRAP)
            ).commit()
        )
    }
    fun verify(value: String): Boolean {
        if (System.currentTimeMillis() < prefs.getLong("blockedUntil", 0) ||
            value.length !in 4..12
        ) {
            return false
        }
        val valid = runCatching {
            val blob = Base64.decode(prefs.getString("pinVerifier", ""), Base64.DEFAULT)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob, 0, 12))
            }
            val bytes = ByteBuffer.wrap(cipher.doFinal(blob, 12, blob.size - 12))
            val salt = ByteArray(16).also { bytes.get(it) }
            val expected = ByteArray(32).also { bytes.get(it) }
            MessageDigest.isEqual(expected, derive(value, salt))
        }.getOrDefault(false)
        val count = if (valid) 0 else prefs.getInt("pinFails", 0) + 1
        prefs.edit().putInt("pinFails", count).putLong(
            "blockedUntil",
            if (count >=
                5
            ) {
                System.currentTimeMillis() + 30_000L
            } else {
                0L
            }
        ).commit()
        return valid
    }
}

internal fun Context.userUnlocked(): Boolean =
    getSystemService(UserManager::class.java)?.isUserUnlocked == true

internal fun Context.bootNumber(): Int =
    Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)

class PanelApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (userUnlocked() && isMainProcess()) startSavedNavigation()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                if (!userUnlocked()) return@setDefaultUncaughtExceptionHandler
                val prefs = getSharedPreferences("panel", MODE_PRIVATE)
                val now = System.currentTimeMillis()
                val recent =
                    prefs.getString("crashes", "").orEmpty().split(',').mapNotNull {
                        it.toLongOrNull()
                    }
                        .filter { now - it in 0..120_000 } + now
                val edit = prefs.edit().putString("crashes", recent.takeLast(3).joinToString(","))
                    .putString("lastCrash", error.javaClass.simpleName)
                if (recent.size >= 3) edit.putString("mode", "SAFEMODE")
                edit.commit()
            } finally {
                previous?.uncaughtException(thread, error)
            }
        }
    }

    private fun isMainProcess(): Boolean {
        val name = if (Build.VERSION.SDK_INT >= 28) {
            Application.getProcessName()
        } else {
            getSystemService(ActivityManager::class.java)?.runningAppProcesses
                ?.firstOrNull { it.pid == android.os.Process.myPid() }?.processName
        }
        return name == packageName
    }
}

private fun Context.startSavedNavigation() {
    if (panelPrefs.getBoolean("outsideEdges", false) ||
        panelPrefs.getBoolean("useShizuku", false)
    ) {
        NavigationBridge.install(this)
    }
}

class AdminReceiver : DeviceAdminReceiver()

internal class Policy(private val activity: LauncherActivity) {
    private val dpm = activity.getSystemService(DevicePolicyManager::class.java)
    private val prefs = activity.getSharedPreferences("panel", Context.MODE_PRIVATE)
    private val admin = ComponentName(activity, AdminReceiver::class.java)
    val owner get() = dpm.isDeviceOwnerApp(activity.packageName)
    fun lock() {
        if (!owner) return
        val packages = dpm.getLockTaskPackages(admin)
        if (!prefs.contains("priorLockPackages")) {
            check(prefs.edit().putStringSet("priorLockPackages", packages.toSet()).commit())
        }
        dpm.setLockTaskPackages(admin, (packages.toSet() + activity.packageName).toTypedArray())
        activity.startLockTask()
    }
    fun rollback() {
        if (!prefs.contains("priorLockPackages")) return
        if (owner) {
            runCatching { activity.stopLockTask() }
            dpm.setLockTaskPackages(
                admin,
                prefs.getStringSet("priorLockPackages", emptySet())!!.toTypedArray()
            )
        }
        prefs.edit().remove("priorLockPackages").apply()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in
            setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)
        ) {
            return
        }
        if (!context.userUnlocked()) return
        context.startSavedNavigation()
        runCatching { DeviceControls.restoreConfirmedAfterBoot(context) }
            .onFailure { android.util.Log.w("PanelBoot", "Backlight recovery failed", it) }
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val selected = context.packageManager.resolveActivity(
            home,
            android.content.pm.PackageManager.MATCH_DEFAULT_ONLY
        )
        if (selected?.activityInfo?.packageName != context.packageName) return
        // Android launches the selected HOME itself on newer releases.
        if (Build.VERSION.SDK_INT <=
            28
        ) {
            context.startActivity(
                Intent(context, LauncherActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
