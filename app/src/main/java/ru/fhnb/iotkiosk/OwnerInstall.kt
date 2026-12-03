package ru.fhnb.iotkiosk

import android.app.Activity
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import ru.fhnb.iotkiosk.features.notice

internal object OwnerInstall {
    private const val PREFERENCES = "update-install"
    private const val DIGEST = "digest"
    private const val SESSION = "session"
    private const val INTERACTIVE = "interactive"

    fun submit(
        context: Context,
        apk: File,
        digest: String,
        mayCommit: () -> Boolean = {
            true
        }
    ): Boolean {
        val policy = context.getSystemService(DevicePolicyManager::class.java)
        if (policy?.isDeviceOwnerApp(context.packageName) != true) return false
        val installer = context.packageManager.packageInstaller
        val prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        if (prefs.getString(INTERACTIVE, null) == digest) return false
        val old = prefs.getInt(SESSION, -1)
        if (old >= 0 && installer.getSessionInfo(old) != null) {
            if (prefs.getString(DIGEST, null) == digest) return true
            installer.abandonSession(old)
        }
        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL
        ).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        var submitted = false
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { output ->
                    apk.inputStream().use { input -> input.copyTo(output, 64 * 1024) }
                    session.fsync(output)
                }
                val intent = Intent(
                    context,
                    UpdateInstallReceiver::class.java
                ).setAction("${context.packageName}.UPDATE_RESULT")
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                if (!mayCommit()) return false
                check(prefs.edit().putInt(SESSION, id).putString(DIGEST, digest).commit())
                session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
                submitted = true
            }
        } finally {
            if (!submitted) {
                runCatching { installer.abandonSession(id) }
                prefs.edit().remove(SESSION).remove(DIGEST).apply()
            }
        }
        return true
    }

    fun interactive(activity: Activity, apk: File) {
        if (!activity.packageManager.canRequestPackageInstalls()) {
            activity.notice(
                "Разрешите установку из IOT Kiosk и нажмите «Установить» ещё раз",
                "Allow installs from IOT Kiosk, then tap Install again"
            )
            activity.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${activity.packageName}")
                )
            )
            return
        }
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.updates", apk)
        activity.startActivity(
            Intent(
                Intent.ACTION_VIEW
            ).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    }

    fun result(context: Context, intent: Intent) {
        if (intent.action != "${context.packageName}.UPDATE_RESULT") return
        val prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        if (id < 0 || id != prefs.getInt(SESSION, -1)) return
        val state = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE
        )
        val edit = prefs.edit().remove(SESSION).remove(DIGEST)
        val digest = prefs.getString(DIGEST, null)
        when (state) {
            PackageInstaller.STATUS_SUCCESS -> {
                edit.remove(INTERACTIVE)
                context.notice("Обновление установлено", "Update installed")
            }

            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                runCatching { context.packageManager.packageInstaller.abandonSession(id) }
                edit.putString(INTERACTIVE, prefs.getString(DIGEST, null))
                context.notice(
                    "Android требует подтверждения. Нажмите «Установить» ещё раз.",
                    "Android requires confirmation. Tap Install again."
                )
            }

            else -> {
                edit.putString(INTERACTIVE, prefs.getString(DIGEST, null))
                context.notice(
                    "Ошибка установки Android ($state). Можно повторить с подтверждением.",
                    "Android install error ($state). Retry with confirmation."
                )
            }
        }
        edit.apply()
        if (state != PackageInstaller.STATUS_SUCCESS) UpdateSchedule.confirmation(context, digest)
    }
}

class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = OwnerInstall.result(context, intent)
}
