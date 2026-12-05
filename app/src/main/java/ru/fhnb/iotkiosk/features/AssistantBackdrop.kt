package ru.fhnb.iotkiosk.features

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy

/**
 * A blurred snapshot of the launcher for the assistant sheet. Android 8.1 on the panel has no
 * cross-window blur, so the sheet shows this image behind itself instead. The copy is taken at
 * a tenth of the screen size: it costs a few kilobytes and the upscale itself softens it.
 */
internal object AssistantBackdrop {
    private const val SCALE = 10
    private const val RADIUS = 2
    private var image: Bitmap? = null
    private var busy = false

    fun capture(activity: Activity, settleMs: Long, then: () -> Unit) {
        if (busy) return
        busy = true
        val main = Handler(Looper.getMainLooper())
        main.postDelayed({
            copy(activity, main) {
                busy = false
                then()
            }
        }, settleMs.coerceAtLeast(0))
    }

    /** Hands the last snapshot to the sheet; a later sheet without a capture gets none. */
    fun take(): Bitmap? = image.also { image = null }

    private fun copy(activity: Activity, main: Handler, done: () -> Unit) {
        image = null
        val decor = activity.window?.decorView
        if (activity.isFinishing || decor == null || decor.width <= 0 || decor.height <= 0) {
            done()
            return
        }
        val target = Bitmap.createBitmap(
            (decor.width / SCALE).coerceAtLeast(1),
            (decor.height / SCALE).coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        val started = runCatching {
            PixelCopy.request(activity.window, target, { result ->
                if (result == PixelCopy.SUCCESS) {
                    soften(target)
                    image = target
                }
                done()
            }, main)
        }
        if (started.isFailure) done()
    }

    private fun soften(bitmap: Bitmap) {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        val buffer = IntArray(pixels.size)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        repeat(2) {
            pass(pixels, buffer, width, height, horizontal = true)
            pass(buffer, pixels, width, height, horizontal = false)
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    }

    private fun pass(src: IntArray, dst: IntArray, width: Int, height: Int, horizontal: Boolean) {
        val lines = if (horizontal) height else width
        val length = if (horizontal) width else height
        val count = RADIUS * 2 + 1
        for (line in 0 until lines) {
            for (i in 0 until length) {
                var red = 0
                var green = 0
                var blue = 0
                for (k in -RADIUS..RADIUS) {
                    val j = (i + k).coerceIn(0, length - 1)
                    val color = src[if (horizontal) line * width + j else j * width + line]
                    red += color shr 16 and 0xFF
                    green += color shr 8 and 0xFF
                    blue += color and 0xFF
                }
                dst[if (horizontal) line * width + i else i * width + line] =
                    (0xFF shl 24) or (red / count shl 16) or (green / count shl 8) or (blue / count)
            }
        }
    }
}
