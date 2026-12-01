package ru.fhnb.iotkiosk.features

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import ru.fhnb.iotkiosk.BuildConfig

internal enum class BridgeState { OFF, MISSING, DENIED, BINDING, READY, UNSUPPORTED }

internal object NavigationBridge {
    private val ui = Handler(Looper.getMainLooper())
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val state = MutableStateFlow(BridgeState.OFF)
    private var context: Context? = null
    private var connection: ServiceConnection? = null
    private var remote: IBinder? = null
    private var supported = 0
    private val pending = AtomicBoolean()
    private const val REQUEST = 3286

    private fun args(c: Context) =
        Shizuku.UserServiceArgs(ComponentName(c, NavigationUserService::class.java))
            .tag("panel-navigation-" + c.applicationInfo.uid).processNameSuffix("navigation")
            .version(BuildConfig.VERSION_CODE).daemon(false).debuggable(false)
    private fun local(c: Context) =
        c.panelPrefs.getBoolean("useShizuku", false) && !c.restrictedPanel
    private fun authorized() = runCatching {
        Shizuku.pingBinder() && Shizuku.getVersion() >= 13 &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun install(activity: Activity) {
        if (context != null) return
        val app = activity.applicationContext
        context = app
        PerimeterWindows.install(activity)
        Shizuku.addBinderDeadListener {
            disconnect()
            state.value =
                if (local(app)) BridgeState.MISSING else BridgeState.OFF
        }
        Shizuku.addRequestPermissionResultListener { code, granted ->
            if (code == REQUEST) {
                if (granted == PackageManager.PERMISSION_GRANTED && local(app)) {
                    refresh()
                } else {
                    disconnect()
                    state.value =
                        if (local(app)) BridgeState.DENIED else BridgeState.OFF
                }
            }
        }
        Shizuku.addBinderReceivedListenerSticky { refresh() }
    }

    fun enable(activity: Activity) {
        install(activity)
        if (activity.restrictedPanel) return
        activity.panelPrefs.edit().putBoolean("useShizuku", true).apply()
        refresh()
        if (state.value == BridgeState.DENIED) {
            runCatching { Shizuku.requestPermission(REQUEST) }.onFailure {
                state.value =
                    BridgeState.MISSING
            }
        }
    }

    fun disable(activity: Activity) {
        activity.panelPrefs.edit().putBoolean("useShizuku", false).apply()
        disconnect()
        state.value = BridgeState.OFF
    }

    private fun disconnect() {
        val old = connection
        connection = null
        remote = null
        supported = 0
        ui.removeCallbacks(bindingTimeout)
        val c = context
        if (old != null && c != null) runCatching { Shizuku.unbindUserService(args(c), old, true) }
        PerimeterWindows.refresh()
    }
    private val bindingTimeout = Runnable {
        if (remote == null &&
            connection != null
        ) {
            disconnect()
            state.value = BridgeState.UNSUPPORTED
        }
    }

    fun refresh() {
        val c = context ?: return
        val blocked = when {
            !local(c) -> BridgeState.OFF

            !runCatching { Shizuku.pingBinder() }.getOrDefault(false) -> BridgeState.MISSING

            !runCatching {
                Shizuku.getVersion() >= 13
            }.getOrDefault(false) -> BridgeState.UNSUPPORTED

            !authorized() -> BridgeState.DENIED

            else -> null
        }
        if (blocked != null) {
            disconnect()
            state.value = blocked
            return
        }
        if (connection != null) return
        state.value = BridgeState.BINDING
        val link = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                if (connection !== this || binder == null) return
                val self = this
                if (!local(c) ||
                    !authorized()
                ) {
                    disconnect()
                    state.value = BridgeState.DENIED
                    return
                }
                work.launch {
                    val mask =
                        withContext(Dispatchers.IO) {
                            runCatching { transact(binder, NavWire.PROBE, 0) }.getOrDefault(0)
                        }
                    if (connection !== self) return@launch
                    ui.removeCallbacks(bindingTimeout)
                    if (mask == 0 || !local(c) || !authorized()) {
                        disconnect()
                        state.value = BridgeState.UNSUPPORTED
                        return@launch
                    }
                    remote = binder
                    supported = mask
                    state.value = BridgeState.READY
                    PerimeterWindows.refresh()
                }
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                if (connection === this) {
                    disconnect()
                    state.value = BridgeState.MISSING
                }
            }
        }
        connection = link
        runCatching {
            Shizuku.bindUserService(args(c), link)
            ui.postDelayed(bindingTimeout, 7000)
        }
            .onFailure {
                disconnect()
                state.value = BridgeState.DENIED
            }
    }

    fun available() = remote?.isBinderAlive == true && state.value == BridgeState.READY

    fun dispatch(action: Int): Boolean {
        val c = context ?: return false
        if (!local(c) || !available() || (supported and NavWire.bit(action)) == 0) return false
        if (!authorized()) {
            disconnect()
            state.value = BridgeState.DENIED
            return false
        }
        val link = remote ?: return false
        if (!pending.compareAndSet(false, true)) return true
        work.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    if (!local(c) || !authorized()) {
                        NavWire.UNSUPPORTED
                    } else {
                        runCatching {
                            transact(link, NavWire.PERFORM, action)
                        }.getOrDefault(NavWire.FAILED)
                    }
                }
                if (!local(c)) return@launch
                if (result == NavWire.UNSUPPORTED && !PanelNavigation.publicAction(action)) {
                    c.notice(
                        "Действие недоступно на этой прошивке",
                        "This firmware does not expose this action"
                    )
                }
                if (result == NavWire.FAILED) {
                    c.notice(
                        "Устройство не подтвердило действие",
                        "The device did not confirm the action"
                    )
                }
            } finally {
                pending.set(false)
            }
        }
        return true
    }

    private fun transact(binder: IBinder, code: Int, action: Int): Int {
        val input = Parcel.obtain()
        val output = Parcel.obtain()
        return try {
            input.writeInterfaceToken(NavWire.NAME)
            if (code == NavWire.PERFORM) input.writeInt(action)
            check(binder.transact(code, input, output, 0))
            output.readException()
            output.readInt()
        } finally {
            output.recycle()
            input.recycle()
        }
    }
}
