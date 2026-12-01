package ru.fhnb.iotkiosk

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Snapshot both settings before touching either. A crash during preview leaves the journal pending. */
internal class DeviceControls(private val a: LauncherActivity) {
    private val resolver = a.contentResolver
    private val journal = a.getSharedPreferences("deviceChanges", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val rollback = Runnable {
        runCatching {
            restoreBrightness()
        }.onFailure { a.say(it.localizedMessage ?: "WRITE_SETTINGS") }
    }
    var pending by mutableStateOf(false)
        private set
    val hasBrightnessGrant get() = Settings.System.canWrite(a)
    val hasBrightnessRecord get() = journal.contains("level")
    val owner get() = a.getSystemService(
        DevicePolicyManager::class.java
    ).isDeviceOwnerApp(a.packageName)

    fun requestSystemBrightness() {
        a.startActivity(
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${a.packageName}"))
        )
    }
    fun recover() {
        if (journal.getBoolean("pending", false)) restoreBrightness()
    }
    fun previewBrightness(percent: Int) {
        require(hasBrightnessGrant) { "WRITE_SETTINGS" }
        val initialMode = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE)
        val level = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS)
        val edit = journal.edit().putBoolean("pending", true)
        if (!hasBrightnessRecord) edit.putInt("level", level).putInt("autoMode", initialMode)
        check(edit.commit())
        pending = true
        handler.removeCallbacks(rollback)
        handler.postDelayed(rollback, 10_000)
        var applied = false
        try {
            check(
                Settings.System.putInt(
                    resolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                )
            )
            check(
                Settings.System.putInt(
                    resolver,
                    Settings.System.SCREEN_BRIGHTNESS,
                    (percent.coerceIn(1, 100) * 255) / 100
                )
            )
            a.window.attributes = a.window.attributes.apply { screenBrightness = -1f }
            applied = true
        } finally {
            if (!applied) rollback.run()
        }
    }
    fun confirm() {
        check(pending)
        check(journal.edit().putBoolean("pending", false).commit())
        pending = false
        handler.removeCallbacks(rollback)
    }
    fun restoreBrightness() {
        if (!hasBrightnessRecord) return
        require(hasBrightnessGrant) { "WRITE_SETTINGS" }
        check(
            Settings.System.putInt(
                resolver,
                Settings.System.SCREEN_BRIGHTNESS,
                journal.getInt("level", 127)
            )
        )
        check(
            Settings.System.putInt(
                resolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                journal.getInt("autoMode", 0)
            )
        )
        check(journal.edit().remove("level").remove("autoMode").remove("pending").commit())
        handler.removeCallbacks(rollback)
        pending = false
        a.window.attributes = a.window.attributes.apply {
            screenBrightness = a.options.brightness / 100f
        }
    }
    fun reboot() {
        check(owner)
        a.getSystemService(
            DevicePolicyManager::class.java
        ).reboot(ComponentName(a, AdminReceiver::class.java))
    }
    fun close() {
        handler.removeCallbacks(rollback)
        if (pending) rollback.run()
    }
}
