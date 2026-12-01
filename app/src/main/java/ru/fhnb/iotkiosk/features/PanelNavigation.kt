package ru.fhnb.iotkiosk.features

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import java.lang.ref.WeakReference

class PanelNavigation : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        active = WeakReference(this)
        PerimeterWindows.refresh()
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
    override fun onUnbind(intent: Intent?): Boolean {
        active.clear()
        PerimeterWindows.refresh()
        return super.onUnbind(intent)
    }

    companion object {
        private var active = WeakReference<PanelNavigation>(null)
        private val actions = setOf(
            GLOBAL_ACTION_BACK,
            GLOBAL_ACTION_HOME,
            GLOBAL_ACTION_RECENTS,
            GLOBAL_ACTION_NOTIFICATIONS,
            GLOBAL_ACTION_QUICK_SETTINGS,
            GLOBAL_ACTION_POWER_DIALOG
        )
        internal fun connected(): Boolean = active.get() != null
        fun action(action: Int): Boolean = NavigationBridge.dispatch(action) || publicAction(action)
        internal fun publicAction(action: Int): Boolean {
            val service = active.get() ?: return false
            if (service.restrictedPanel && action != GLOBAL_ACTION_POWER_DIALOG) return false
            return action in actions && service.performGlobalAction(action)
        }
    }
}
