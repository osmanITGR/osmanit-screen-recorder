package com.osmanit.screenrecorder.recording

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import androidx.core.graphics.createBitmap
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

object ImagePixels {

    /**
     * Copies tightly packed RGBA rows out of an image plane. Many devices pad each row (rowStride larger than
     * width × pixelStride), which would otherwise shear the picture.
     */
    fun packRows(src: ByteBuffer, width: Int, height: Int, rowStride: Int, pixelStride: Int): ByteBuffer {
        val rowBytes = width * pixelStride
        val out = ByteBuffer.allocate(rowBytes * height)
        val row = ByteArray(rowBytes)
        for (y in 0 until height) {
            src.position(y * rowStride)
            src.get(row, 0, rowBytes)
            out.put(row)
        }
        out.rewind()
        return out
    }
}

object ScreenCapture {

    private const val TAG = "ScreenCapture"
    private const val TIMEOUT_MS = 2_500L

    /**
     * Captures a single frame. [attach] must route a display into the given surface (called on the caller's thread).
     * [done] receives the bitmap, or null on failure or timeout, on a background thread before the surface is torn
     * down — so it must detach the display first thing.
     */
    fun grab(width: Int, height: Int, attach: (Surface) -> Unit, done: (Bitmap?) -> Unit) {
        val thread = HandlerThread("screen-capture").apply { start() }
        val handler = Handler(thread.looper)
        @SuppressLint("WrongConstant") // RGBA_8888 is a valid ImageReader format
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        val finished = AtomicBoolean(false)

        fun finish(bitmap: Bitmap?) {
            if (!finished.compareAndSet(false, true)) return
            try {
                done(bitmap)
            } finally {
                reader.close()
                thread.quitSafely()
            }
        }

        reader.setOnImageAvailableListener({ source ->
            val image = runCatching { source.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            val bitmap = try {
                toBitmap(image)
            } catch (e: Exception) {
                Log.e(TAG, "Frame conversion failed", e)
                null
            } finally {
                image.close()
            }
            finish(bitmap)
        }, handler)
        handler.postDelayed({ finish(null) }, TIMEOUT_MS)
        try {
            attach(reader.surface)
        } catch (e: Exception) {
            Log.e(TAG, "Could not attach capture surface", e)
            handler.post { finish(null) }
        }
    }

    private fun toBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val pixels = ImagePixels.packRows(plane.buffer, image.width, image.height, plane.rowStride, plane.pixelStride)
        return createBitmap(image.width, image.height).apply { copyPixelsFromBuffer(pixels) }
    }
}
