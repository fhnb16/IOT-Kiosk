package ru.fhnb.iotkiosk.features

import android.app.Activity
import android.app.Application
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
import ru.fhnb.iotkiosk.userUnlocked

internal enum class BridgeState {
    OFF,
    MISSING,
    DENIED,
    BINDING,
    RETRYING,
    STOPPED,
    READY,
    UNSUPPORTED
}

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

    private val retryDelays = longArrayOf(1000, 3000, 8000, 20000)
    private var retries = 0
    private var death: IBinder.DeathRecipient? = null
    private val stable = Runnable { if (available()) retries = 0 }
    private val retry = Runnable {
        if (state.value == BridgeState.RETRYING) refresh(retryNow = true)
    }

    /** BootReceiver, the accessibility service and the launcher share the same process. */
    fun install(c: Context) {
        if (!c.userUnlocked()) return
        val app = c.applicationContext as Application
        if (context == null) {
            context = app
            PerimeterWindows.install(app)
            Shizuku.addBinderDeadListener {
                if (Shizuku.pingBinder()) return@addBinderDeadListener
                disconnect()
                state.value = if (local(app)) BridgeState.MISSING else BridgeState.OFF
            }
            Shizuku.addRequestPermissionResultListener { code, _ ->
                if (code == REQUEST) restart()
            }
            Shizuku.addBinderReceivedListenerSticky { restart() }
        }
        refresh()
        PerimeterWindows.refresh()
    }

    private fun restart() {
        retries = 0
        ui.removeCallbacks(retry)
        refresh(retryNow = true)
    }

    fun enable(activity: Activity) {
        install(activity)
        if (activity.restrictedPanel) return
        activity.panelPrefs.edit().putBoolean("useShizuku", true).apply()
        restart()
        if (state.value == BridgeState.DENIED) {
            runCatching { Shizuku.requestPermission(REQUEST) }.onFailure { refresh() }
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
        death?.let { listener -> runCatching { remote?.unlinkToDeath(listener, 0) } }
        death = null
        remote = null
        supported = 0
        ui.removeCallbacks(bindingTimeout)
        ui.removeCallbacks(retry)
        ui.removeCallbacks(stable)
        val c = context
        if (old != null && c != null) runCatching { Shizuku.unbindUserService(args(c), old, true) }
        PerimeterWindows.refresh()
    }

    private val bindingTimeout = Runnable { connection?.let { lost(it) } }

    private fun blocked(c: Context): BridgeState? = when {
        !local(c) -> BridgeState.OFF
        !runCatching { Shizuku.pingBinder() }.getOrDefault(false) -> BridgeState.MISSING
        !runCatching { Shizuku.getVersion() >= 13 }.getOrDefault(false) -> BridgeState.UNSUPPORTED
        !authorized() -> BridgeState.DENIED
        else -> null
    }

    private fun lost(link: ServiceConnection) {
        if (link !== connection) return
        disconnect()
        val c = context ?: return
        val reason = blocked(c)
        if (reason != null) {
            state.value = reason
            return
        }
        val delay = retryDelays.getOrNull(retries)
        if (delay == null) {
            state.value = BridgeState.STOPPED
            return
        }
        retries++
        state.value = BridgeState.RETRYING
        ui.postDelayed(retry, delay)
    }

    fun refresh(retryNow: Boolean = false) {
        val c = context ?: return
        val reason = blocked(c)
        if (reason != null) {
            disconnect()
            state.value = reason
            return
        }
        if (connection != null) {
            if (remote?.isBinderAlive == false) connection?.let { lost(it) }
            return
        }
        if (!retryNow && state.value in setOf(BridgeState.RETRYING, BridgeState.STOPPED)) return
        state.value = BridgeState.BINDING
        val link = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val self = this
                if (connection !== self) return
                if (binder == null || !binder.isBinderAlive) {
                    lost(self)
                    return
                }
                if (blocked(c) != null) {
                    refresh()
                    return
                }
                val listener = IBinder.DeathRecipient { ui.post { lost(self) } }
                remote = binder
                death = listener
                if (runCatching { binder.linkToDeath(listener, 0) }.isFailure) {
                    lost(self)
                    return
                }
                work.launch {
                    val probe = withContext(Dispatchers.IO) {
                        runCatching { transact(binder, NavWire.PROBE, 0) }
                    }
                    if (connection !== self) return@launch
                    if (probe.isFailure || !binder.isBinderAlive) {
                        lost(self)
                        return@launch
                    }
                    val unavailable = blocked(c)
                    if (unavailable != null || probe.getOrThrow() == 0) {
                        disconnect()
                        state.value = unavailable ?: BridgeState.UNSUPPORTED
                        return@launch
                    }
                    ui.removeCallbacks(bindingTimeout)
                    supported = probe.getOrThrow()
                    state.value = BridgeState.READY
                    ui.postDelayed(stable, 60000)
                    PerimeterWindows.refresh()
                }
            }
            override fun onServiceDisconnected(name: ComponentName?) = lost(this)
            override fun onBindingDied(name: ComponentName?) = lost(this)
            override fun onNullBinding(name: ComponentName?) = lost(this)
        }
        connection = link
        ui.postDelayed(bindingTimeout, 7000)
        runCatching { Shizuku.bindUserService(args(c), link) }.onFailure { lost(link) }
    }

    fun available() = remote?.isBinderAlive == true && state.value == BridgeState.READY

    fun supports(action: Int) = available() && (supported and NavWire.bit(action)) != 0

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
