package ru.fhnb.iotkiosk

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import ru.fhnb.iotkiosk.features.words

internal object UpdateSchedule {
    val intervals = listOf(1, 6, 12, 24)
    private const val WORK = "check-stable-updates"
    const val NOTIFICATION_ID = 24
    fun preferences(context: Context) =
        context.getSharedPreferences("scheduled-updates", Context.MODE_PRIVATE)

    fun configure(context: Context, enabled: Boolean, hours: Int) {
        require(hours in intervals)
        val settings = preferences(context)
        settings.edit().putBoolean("enabled", enabled).putInt("hours", hours).apply()
        val manager = WorkManager.getInstance(context)
        if (!enabled) {
            manager.cancelUniqueWork(WORK)
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
            return
        }
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(
            hours.toLong(),
            TimeUnit.HOURS,
            15,
            TimeUnit.MINUTES
        )
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            .setInitialDelay(hours * 60L + Random.nextLong(-15L, 16L), TimeUnit.MINUTES)
            .build()
        manager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun failureDelayMillis(failures: Int): Long {
        val hours = (1L shl (failures.coerceIn(1, 6) - 1)).coerceAtMost(24)
        return TimeUnit.HOURS.toMillis(hours)
    }
}

class UpdateCheckWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    // Preserve failure status and limit background requests for HTTP, JSON or platform errors.
    @Suppress("TooGenericExceptionCaught")
    override fun doWork(): Result {
        val context = applicationContext
        val settings = UpdateSchedule.preferences(context)
        val now = System.currentTimeMillis()
        if (!settings.getBoolean("enabled", false) ||
            settings.getLong("nextAllowed", 0) > now
        ) {
            return Result.success()
        }
        try {
            val release = Updates.check(context)
            if (isStopped || !settings.getBoolean("enabled", false)) return Result.success()
            val edit = settings.edit().putLong(
                "last",
                now
            ).putInt("failures", 0).remove("nextAllowed").remove("error")
            edit.putString("result", if (release == null) "current" else "available")
            edit.putString("version", release?.name)
            if (release != null && settings.getLong("notified", 0) != release.code &&
                notifyUpdate(context, release)
            ) {
                edit.putLong("notified", release.code)
            }
            edit.apply()
        } catch (error: Exception) {
            if (isStopped || !settings.getBoolean("enabled", false)) return Result.success()
            val failures = (settings.getInt("failures", 0) + 1).coerceAtMost(6)
            val description = if (error is IOException) {
                error.message?.take(
                    100
                )
            } else {
                error.javaClass.simpleName
            }
            settings.edit().putLong(
                "last",
                now
            ).putString("result", "error").putString("error", description)
                .putInt("failures", failures).putLong(
                    "nextAllowed",
                    now + UpdateSchedule.failureDelayMillis(failures)
                ).apply()
        }
        return Result.success()
    }

    private fun notifyUpdate(context: Context, release: Release): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return false
        val channel = "updates"
        manager.createNotificationChannel(
            NotificationChannel(
                channel,
                context.words("Обновления", "Updates"),
                NotificationManager.IMPORTANCE_LOW
            )
        )
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, LauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val message = Notification.Builder(context, channel)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(
                context.words("Доступно обновление IOT Kiosk", "IOT Kiosk update available")
            )
            .setContentText(release.name).setContentIntent(open).setAutoCancel(true)
            .build()
        manager.notify(UpdateSchedule.NOTIFICATION_ID, message)
        return true
    }
}
