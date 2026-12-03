package ru.fhnb.iotkiosk

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class AdbRestart { VERIFIED, DISABLED, NO_ROOT, UNVERIFIED, TIMEOUT }

/** Fixed maintenance operation initiated from the local device settings screen. */
internal suspend fun restartAdb(): AdbRestart = withContext(Dispatchers.IO) {
    val command = """
        [ "$(id -u)" = 0 ] || exit 3
        old=$(/system/bin/pidof adbd)
        if [ -z "${'$'}old" ] && [ "$(/system/bin/settings get global adb_enabled)" != 1 ]; then
            exit 2
        fi
        /system/bin/setprop ctl.restart adbd || exit 4
        for attempt in 1 2 3 4 5 6; do
            /system/bin/sleep 1
            now=$(/system/bin/pidof adbd)
            if [ -n "${'$'}now" ] && [ "${'$'}now" != "${'$'}old" ]; then exit 0; fi
        done
        exit 4
    """.trimIndent()
    val process = try {
        ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
    } catch (_: IOException) {
        return@withContext AdbRestart.NO_ROOT
    }
    try {
        if (!process.waitFor(30, TimeUnit.SECONDS)) return@withContext AdbRestart.TIMEOUT
        when (process.exitValue()) {
            0 -> AdbRestart.VERIFIED
            2 -> AdbRestart.DISABLED
            4 -> AdbRestart.UNVERIFIED
            else -> AdbRestart.NO_ROOT
        }
    } finally {
        process.destroyForcibly()
        process.inputStream.close()
        process.outputStream.close()
        process.errorStream.close()
    }
}
