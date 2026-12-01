package ru.fhnb.iotkiosk.features

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect

object PanelSplit {
    fun available(activity: Activity): Boolean {
        val memory = activity.getSystemService(ActivityManager::class.java) ?: return false
        if (memory.isLowRamDevice || activity.restrictedPanel) return false
        val info = ActivityManager.MemoryInfo().also(memory::getMemoryInfo)
        return info.totalMem >= 2_000_000_000L && (
            activity.isInMultiWindowMode ||
                activity.packageManager.hasSystemFeature(
                    PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT
                )
            )
    }

    /** In split-screen the user controls the divider. Freeform bounds are a request to the WM. */
    fun launch(activity: Activity, packageName: String, ratioPct: Int): Boolean {
        if (!available(activity) || packageName == activity.packageName) return false
        val intent = activity.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        val options = ActivityOptions.makeBasic()
        if (activity.packageManager.hasSystemFeature(
                PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT
            )
        ) {
            val area = Rect().also { activity.window.decorView.getWindowVisibleDisplayFrame(it) }
            val split = ratioPct.coerceIn(20, 80)
            if (area.width() > area.height()) {
                area.left += area.width() * split / 100
            } else {
                area.top += area.height() * split / 100
            }
            options.launchBounds = area
        }
        return runCatching {
            activity.startActivity(intent, options.toBundle())
            true
        }.getOrDefault(false)
    }
}
