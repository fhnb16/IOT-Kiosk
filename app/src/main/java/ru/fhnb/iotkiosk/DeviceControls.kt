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

/** Records the original setting separately from the last explicitly confirmed trial. */
internal class DeviceControls(private val a: LauncherActivity) {
    private val journal = a.getSharedPreferences("deviceChanges", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val rollback = Runnable {
        runCatching { cancelPreview() }.onFailure {
            pending = false
            a.say(it.localizedMessage ?: "WRITE_SETTINGS")
        }
    }
    var pending by mutableStateOf(false)
        private set
    val hasBrightnessGrant get() = Settings.System.canWrite(a)
    val hasBrightnessRecord get() = journal.contains("level")
    val needsBrightnessPermission get() = hasBrightnessRecord && !hasBrightnessGrant
    val followsSystemBrightness get() = journal.contains("confirmedLevel") && hasBrightnessGrant
    val owner get() = a.getSystemService(
        DevicePolicyManager::class.java
    ).isDeviceOwnerApp(a.packageName)

    fun requestSystemBrightness() {
        a.startActivity(
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${a.packageName}"))
        )
    }

    fun recover() {
        if (!hasBrightnessGrant) return
        if (!pending && journal.getBoolean("pending", false)) cancelPreview()
        restoreConfirmedAfterBoot(a)
    }

    fun useWindowBrightness() {
        if (journal.getBoolean("pending", false) && hasBrightnessGrant) cancelPreview()
        check(journal.edit().remove("confirmedLevel").remove("appliedBoot").commit())
    }

    fun previewBrightness(percent: Int) {
        require(hasBrightnessGrant) { "WRITE_SETTINGS" }
        val mode = Settings.System.getInt(a.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE)
        val level = Settings.System.getInt(a.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        val wanted = percent.coerceIn(1, 100) * 255 / 100
        val edit = journal.edit().putBoolean("pending", true).putInt("candidate", wanted)
        if (!journal.getBoolean("pending", false)) {
            edit.putInt("trialLevel", level).putInt("trialMode", mode)
                .putBoolean("priorRecord", hasBrightnessRecord)
        }
        if (!hasBrightnessRecord) edit.putInt("level", level).putInt("autoMode", mode)
        check(edit.commit())
        pending = true
        handler.removeCallbacks(rollback)
        handler.postDelayed(rollback, 10_000)
        var applied = false
        try {
            writeBrightness(a, wanted, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            a.window.attributes = a.window.attributes.apply { screenBrightness = -1f }
            applied = true
        } finally {
            if (!applied) rollback.run()
        }
    }

    fun confirm() {
        check(pending && hasBrightnessGrant)
        check(
            journal.edit().putInt("confirmedLevel", journal.getInt("candidate", -1))
                .putInt("appliedBoot", a.bootNumber()).remove("candidate")
                .remove(
                    "trialLevel"
                ).remove("trialMode").remove("priorRecord").remove("pending").commit()
        )
        pending = false
        handler.removeCallbacks(rollback)
    }

    private fun cancelPreview() {
        if (!journal.getBoolean("pending", false)) return
        require(hasBrightnessGrant) { "WRITE_SETTINGS" }
        writeBrightness(
            a,
            journal.getInt("trialLevel", journal.getInt("level", 127)),
            journal.getInt("trialMode", journal.getInt("autoMode", 0))
        )
        val edit = journal.edit().remove("candidate").remove("pending")
            .remove("trialLevel").remove("trialMode").remove("priorRecord")
        if (!journal.getBoolean("priorRecord", false)) edit.remove("autoMode").remove("level")
        check(edit.commit())
        finishRollback()
    }

    fun restoreBrightness() {
        if (!hasBrightnessRecord) return
        require(hasBrightnessGrant) { "WRITE_SETTINGS" }
        writeBrightness(a, journal.getInt("level", 127), journal.getInt("autoMode", 0))
        check(journal.edit().clear().commit())
        finishRollback()
    }

    private fun finishRollback() {
        handler.removeCallbacks(rollback)
        pending = false
        a.window.attributes = a.window.attributes.apply {
            screenBrightness = if (followsSystemBrightness) -1f else a.options.brightness / 100f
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

    companion object {
        internal fun restoreConfirmedAfterBoot(c: Context) {
            if (!c.userUnlocked() || !Settings.System.canWrite(c)) return
            val journal = c.getSharedPreferences("deviceChanges", Context.MODE_PRIVATE)
            if (journal.getBoolean("pending", false)) return
            val wanted = journal.getInt("confirmedLevel", -1)
            val boot = c.bootNumber()
            if (wanted !in 1..255 || boot < 0 || boot == journal.getInt("appliedBoot", -1)) return
            if (c.getSharedPreferences("panel", Context.MODE_PRIVATE)
                    .getString("mode", "PANEL") == "SAFEMODE"
            ) {
                return
            }
            writeBrightness(c, wanted, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            check(journal.edit().putInt("appliedBoot", boot).commit())
        }

        private fun writeBrightness(c: Context, level: Int, mode: Int) {
            val resolver = c.contentResolver
            if (Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, -1) != level) {
                check(Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, level))
            }
            if (Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, -1) !=
                mode
            ) {
                check(
                    Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, mode)
                )
            }
        }
    }
}
