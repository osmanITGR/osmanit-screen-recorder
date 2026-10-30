package com.osmanit.screenrecorder.recording

import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Watches a second, tiny mirror display and reports once, through [onBlocked], when the captured screen goes
 * blank because the foreground app blocks recording. It samples slowly at a low resolution, so the cost on top
 * of the recording is negligible, and stops itself after the first detection since one warning per session is
 * enough. It never alters the recording — it only lets the app explain a black stretch to the user.
 */
class SecureContentSampler(
    private val projection: MediaProjection,
    private val screenWidth: Int,
    private val screenHeight: Int,
    private val densityDpi: Int,
    private val onBlocked: () -> Unit,
) {
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private val monitor = SecureContentMonitor()
    @Volatile private var running = false

    @SuppressLint("WrongConstant") // RGBA_8888 is a valid ImageReader format
    fun start() {
        val scale = SAMPLE_MAX_SIDE.toFloat() / max(screenWidth, screenHeight)
        val width = even((screenWidth * scale).roundToInt())
        val height = even((screenHeight * scale).roundToInt())
        val worker = HandlerThread("secure-sampler").apply { start() }
        val workerHandler = Handler(worker.looper)
        val imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        try {
            display = projection.createVirtualDisplay(
                "SecureSampler", width, height, densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, imageReader.surface, null, workerHandler,
            )
        } catch (e: Exception) {
            Log.w(TAG, "Could not start secure-content sampler", e)
            imageReader.close()
            worker.quitSafely()
            return
        }
        reader = imageReader
        thread = worker
        handler = workerHandler
        running = true
        workerHandler.postDelayed(sample, FIRST_DELAY_MS)
    }

    fun stop() {
        running = false
        display?.release()
        display = null
        reader?.close()
        reader = null
        thread?.quitSafely()
        thread = null
        handler = null
    }

    private val sample = object : Runnable {
        override fun run() {
            if (!running) return
            val image = runCatching { reader?.acquireLatestImage() }.getOrNull()
            if (image != null) {
                try {
                    val plane = image.planes[0]
                    val fraction = SecureContentDetector.nearBlackFraction(
                        plane.buffer, image.width, image.height, plane.rowStride, plane.pixelStride,
                    )
                    if (monitor.onFraction(fraction)) {
                        running = false
                        onBlocked()
                        return
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Sampling frame failed", e)
                } finally {
                    image.close()
                }
            }
            if (running) handler?.postDelayed(this, INTERVAL_MS)
        }
    }

    private fun even(value: Int) = max(2, value / 2 * 2)

    private companion object {
        const val TAG = "SecureContentSampler"
        const val SAMPLE_MAX_SIDE = 160
        const val FIRST_DELAY_MS = 1_500L
        const val INTERVAL_MS = 2_500L
    }
}
