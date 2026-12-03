package ru.fhnb.iotkiosk.features

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.mutableStateOf
import java.lang.ref.WeakReference
import ru.fhnb.iotkiosk.bootNumber
import ru.fhnb.iotkiosk.userUnlocked

class PanelNavigation : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        active.value = WeakReference(this)
        val boot = bootNumber()
        if (boot >= 0) observation(this).edit().putInt("connectedBoot", boot).apply()
        if (userUnlocked()) NavigationBridge.install(this)
    }
    internal var foregroundPackage: String? = null
        private set
    private var observing = false
    internal fun observePackages(enabled: Boolean) {
        if (enabled == observing) return
        val info = serviceInfo ?: return
        info.eventTypes = if (enabled) AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED else 0
        serviceInfo = info
        observing = enabled
        foregroundPackage = null
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!observing || event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (foregroundPackage != pkg) {
            foregroundPackage = pkg
            PerimeterWindows.refresh()
        }
    }
    override fun onInterrupt() = Unit
    override fun onUnbind(intent: Intent?): Boolean {
        release()
        return super.onUnbind(intent)
    }
    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    private fun release() {
        if (active.value.get() !== this) return
        active.value = WeakReference(null)
        if (userUnlocked()) PerimeterWindows.refresh()
    }

    companion object {
        private val active = mutableStateOf(WeakReference<PanelNavigation>(null))
        private fun observation(c: Context) =
            c.createDeviceProtectedStorageContext().getSharedPreferences("navigationBoot", 0)

        internal fun needsRecovery(c: Context): Boolean {
            if (connected()) return false
            val last = observation(c).getInt("connectedBoot", -1)
            if (last < 0 || last >= c.bootNumber()) return false
            val enabled = Settings.Secure.getString(
                c.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            val component = ComponentName(c, PanelNavigation::class.java)
            return enabled.split(':').none { ComponentName.unflattenFromString(it) == component }
        }
        private val actions = setOf(
            GLOBAL_ACTION_BACK,
            GLOBAL_ACTION_HOME,
            GLOBAL_ACTION_RECENTS,
            GLOBAL_ACTION_NOTIFICATIONS,
            GLOBAL_ACTION_QUICK_SETTINGS,
            GLOBAL_ACTION_POWER_DIALOG
        )
        internal fun connected(): Boolean = active.value.get() != null
        internal fun overlayService(): PanelNavigation? = active.value.get()
        fun action(action: Int): Boolean = NavigationBridge.dispatch(action) || publicAction(action)
        internal fun publicAction(action: Int): Boolean {
            val service = active.value.get() ?: return false
            if (!service.userUnlocked()) return false
            if (service.restrictedPanel && action != GLOBAL_ACTION_POWER_DIALOG) return false
            return action in actions && service.performGlobalAction(action)
        }
    }
}
