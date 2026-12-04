package ru.fhnb.iotkiosk

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.IOException
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import ru.fhnb.iotkiosk.features.words

internal enum class DeliveryMode { MANUAL, NIGHT, IMMEDIATE }

internal fun nightDelay(now: ZonedDateTime, start: Int, end: Int): Long {
    require(start in 0..1439 && end in 0..1439 && start != end)
    fun inWindow(at: ZonedDateTime): Boolean {
        val minute = at.hour * 60 + at.minute
        return if (start < end) minute in start until end else minute >= start || minute < end
    }
    if (inWindow(now)) return 0
    val time = LocalTime.of(start / 60, start % 60)
    val rules = now.zone.rules
    val instant = now.toInstant()
    // Both occurrences of a repeated local time are valid starts. A clock change
    // can also take the panel straight into a window whose start was skipped.
    val starts = generateSequence(now.toLocalDate()) { it.plusDays(1) }.map { it.atTime(time) }
        .flatMap { local -> rules.getValidOffsets(local).map { local.toInstant(it) }.sorted() }
    val nextStart = starts.first { it > instant }
    val transition = rules.nextTransition(instant)?.instant
    val next = if (transition != null && transition < nextStart &&
        inWindow(transition.atZone(now.zone))
    ) {
        transition
    } else {
        nextStart
    }
    return Duration.between(instant, next).toMillis().coerceAtLeast(1)
}

internal object UpdateSchedule {
    const val OPEN = "ru.fhnb.iotkiosk.action.OPEN_UPDATES"
    private const val DELIVERY = "deliver-stable-update"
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
            manager.cancelUniqueWork(DELIVERY)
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
        enqueue(context)
    }

    fun mode(c: Context): DeliveryMode = DeliveryMode.entries.firstOrNull {
        it.name == preferences(c).getString("mode", null)
    } ?: DeliveryMode.MANUAL

    fun policy(c: Context, mode: DeliveryMode, start: Int, end: Int) {
        require(start in 0..1439 && end in 0..1439 && start != end)
        preferences(c).edit().putString("mode", mode.name).putInt("start", start)
            .putInt("end", end).remove("notified").apply()
        c.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        enqueue(c, replace = true)
    }

    fun delay(c: Context): Long {
        if (mode(c) != DeliveryMode.NIGHT) return 0
        val p = preferences(c)
        return nightDelay(ZonedDateTime.now(), p.getInt("start", 120), p.getInt("end", 300))
    }

    fun discovered(c: Context, release: Release?) {
        val p = preferences(c)
        val changed = p.getLong("code", 0) != (release?.code ?: 0L)
        p.edit().putLong("code", release?.code ?: 0).putString("version", release?.name)
            .putString("sha", release?.asset?.sha).putString("notes", release?.changelog).apply()
        if (release == null) {
            c.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
            WorkManager.getInstance(c).cancelUniqueWork(DELIVERY)
        } else {
            enqueue(c, replace = changed)
        }
    }

    fun enqueue(c: Context, replace: Boolean = false) {
        val p = preferences(c)
        val code = p.getLong("code", 0)
        if (!p.getBoolean("enabled", false) || code <= BuildConfig.VERSION_CODE) return
        val request = OneTimeWorkRequestBuilder<UpdateDeliveryWorker>()
            .setInitialDelay(delay(c), TimeUnit.MILLISECONDS).build()
        WorkManager.getInstance(c).enqueueUniqueWork(
            DELIVERY,
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun confirmation(c: Context, digest: String?) {
        val p = preferences(c)
        if (digest == null || digest != p.getString("sha", null)) return
        p.edit().putString("needsTap", digest).remove("notified").apply()
        enqueue(c, replace = true)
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
}

class UpdateDeliveryWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val c = applicationContext
        val p = UpdateSchedule.preferences(c)
        val code = p.getLong("code", 0)
        fun current() = !isStopped && p.getBoolean("enabled", false) &&
            code > BuildConfig.VERSION_CODE && p.getLong("code", 0) == code
        if (!current()) return Result.success()
        if (UpdateSchedule.delay(c) > 0) {
            UpdateSchedule.enqueue(c, replace = true)
            return Result.success()
        }
        val mode = UpdateSchedule.mode(c)
        val owner =
            c.getSystemService(DevicePolicyManager::class.java)?.isDeviceOwnerApp(c.packageName) ==
                true
        val digest = p.getString("sha", null)
        fun report(issue: Exception) {
            if (current()) {
                android.util.Log.w(
                    "UpdateDelivery",
                    "Scheduled install unavailable",
                    issue
                )
            }
        }
        if (mode != DeliveryMode.MANUAL && owner && p.getString("needsTap", "") != digest &&
            p.getString("submitted", "") != digest && !c.restrictedUpdateMode()
        ) {
            try {
                val release = Updates.check(c, schedule = false)
                if (release?.asset?.sha != digest || release == null) {
                    if (current()) UpdateSchedule.discovered(c, release)
                    return Result.success()
                }
                val accepted = Updates.installScheduled(c, release) {
                    current() && UpdateSchedule.mode(c) == mode && UpdateSchedule.delay(c) == 0L &&
                        !c.restrictedUpdateMode()
                }
                if (accepted) {
                    p.edit().putString("submitted", digest).apply()
                    return Result.success()
                }
            } catch (issue: IOException) {
                report(issue)
                if (runAttemptCount < 3 && current()) return Result.retry()
            } catch (issue: IllegalArgumentException) {
                report(issue)
            } catch (issue: IllegalStateException) {
                report(issue)
            } catch (issue: SecurityException) {
                report(issue)
            }
        } else if (p.getString("submitted", "") == digest &&
            p.getString("needsTap", "") != digest
        ) {
            return Result.success()
        }
        if (!current() || UpdateSchedule.mode(c) != mode) return Result.success()
        if (UpdateSchedule.delay(c) > 0) {
            UpdateSchedule.enqueue(c, replace = true)
        } else if (p.getLong("notified", 0) != code &&
            notifyUpdate(c, p.getString("version", "").orEmpty())
        ) {
            p.edit().putLong("notified", code).apply()
        }
        return Result.success()
    }

    private fun Context.restrictedUpdateMode() =
        getSharedPreferences("panel", Context.MODE_PRIVATE).getString("mode", "PANEL") in
            setOf("KIOSK", "SAFEMODE")

    private fun notifyUpdate(context: Context, version: String): Boolean {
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
        if (manager.getNotificationChannel(channel).importance ==
            NotificationManager.IMPORTANCE_NONE
        ) {
            return false
        }
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, LauncherActivity::class.java)
                .setAction(UpdateSchedule.OPEN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val message = Notification.Builder(context, channel)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(
                context.words("Доступно обновление IOT Kiosk", "IOT Kiosk update available")
            )
            .setContentText(version).setContentIntent(open).setAutoCancel(true)
            .build()
        manager.notify(UpdateSchedule.NOTIFICATION_ID, message)
        return true
    }
}
