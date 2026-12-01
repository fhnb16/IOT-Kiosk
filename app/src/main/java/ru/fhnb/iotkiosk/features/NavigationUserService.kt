package ru.fhnb.iotkiosk.features

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.os.SystemClock
import androidx.annotation.Keep
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.system.exitProcess

internal object NavWire {
    const val NAME = "ru.fhnb.iotkiosk.navigation.v1"
    const val PROBE = IBinder.FIRST_CALL_TRANSACTION
    const val PERFORM = PROBE + 1
    const val DESTROY = 16777115
    const val OK = 1
    const val UNSUPPORTED = 0
    const val FAILED = -1
    fun bit(action: Int) = if (action in 1..6) 1 shl action else 0
}

/** Constructed only by the Shizuku v13+ service loader. This is not an exported Android service. */
@Keep
class NavigationUserService @Keep constructor(context: Context) : Binder() {
    private val appUid = context.applicationInfo.uid
    private val busy = AtomicBoolean()
    private var expiresAt = 0L
    private var available = 0
    private var input = emptyList<String>()
    private val statusbar = listOf("/system/bin/cmd", "statusbar")
    private val keys = mapOf(
        AccessibilityService.GLOBAL_ACTION_BACK to "4",
        AccessibilityService.GLOBAL_ACTION_HOME to "3",
        AccessibilityService.GLOBAL_ACTION_RECENTS to "187"
    )
    private val commands = mapOf(
        AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS to "expand-notifications",
        AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS to "expand-settings",
        AccessibilityService.GLOBAL_ACTION_POWER_DIALOG to "power-dialog"
    )

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code == NavWire.DESTROY && Binder.getCallingUid() in setOf(0, 2000, appUid) &&
            Process.myUid() in setOf(0, 2000)
        ) {
            exitProcess(0)
        }
        if (code != NavWire.PROBE &&
            code != NavWire.PERFORM
        ) {
            return super.onTransact(code, data, reply, flags)
        }
        if (Binder.getCallingUid() != appUid) throw SecurityException("Caller UID")
        data.enforceInterface(NavWire.NAME)
        val operation = if (code == NavWire.PERFORM) data.readInt() else 0
        check(data.dataAvail() == 0) { "Unexpected arguments" }
        val result = if (busy.compareAndSet(false, true)) {
            try {
                probe()
                when {
                    code == NavWire.PROBE -> available
                    NavWire.bit(operation) and available == 0 -> NavWire.UNSUPPORTED
                    else -> perform(operation)
                }
            } catch (
                _: Exception
            ) {
                if (code == NavWire.PROBE) 0 else NavWire.FAILED
            } finally {
                busy.set(false)
            }
        } else if (code == NavWire.PROBE) {
            0
        } else {
            NavWire.FAILED
        }
        reply?.writeNoException()
        reply?.writeInt(result)
        return true
    }

    private fun probe() {
        val now = SystemClock.elapsedRealtime()
        if (expiresAt > now) return
        input = when {
            execute(
                listOf("/system/bin/cmd", "input", "help"),
                950
            ).second.contains("keyevent") -> listOf("/system/bin/cmd", "input")

            execute(
                listOf("/system/bin/input"),
                950
            ).second.contains("keyevent") -> listOf("/system/bin/input")

            else -> emptyList()
        }
        available = 0
        if (input.isNotEmpty()) for (key in keys.keys) available = available or NavWire.bit(key)
        val help = execute(statusbar + "help", 950).second
        for ((key, name) in commands) {
            if (help.lineSequence().any { it.trim().substringBefore(' ') == name }) {
                available = available or NavWire.bit(key)
            }
        }
        expiresAt = now + 60_000
    }

    private fun perform(action: Int): Int {
        val argv = when (action) {
            in keys -> input + listOf("keyevent", keys.getValue(action))
            in commands -> statusbar + commands.getValue(action)
            else -> return NavWire.UNSUPPORTED
        }
        return if (execute(argv).first == 0) NavWire.OK else NavWire.FAILED
    }

    /** All argv values originate in the finite maps above. Binder callers can only send an int. */
    private fun execute(argv: List<String>, timeoutMs: Long = 1500): Pair<Int, String> {
        val process = ProcessBuilder(argv).redirectErrorStream(true).start()
        val out = StringBuilder()
        val reader = thread(isDaemon = true, name = "nav-output") {
            runCatching {
                process.inputStream.bufferedReader().use { stream ->
                    val buffer = CharArray(2048)
                    while (true) {
                        val n = stream.read(buffer)
                        if (n < 0) break
                        val remaining = 32_768 - out.length
                        if (remaining > 0) out.append(buffer, 0, minOf(remaining, n))
                    }
                }
            }
        }
        return try {
            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                -1 to
                    ""
            } else {
                reader.join(80)
                process.exitValue() to if (reader.isAlive) "" else out.toString()
            }
        } finally {
            process.destroy()
            runCatching { process.inputStream.close() }
        }
    }
}
