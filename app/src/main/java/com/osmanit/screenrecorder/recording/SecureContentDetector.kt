package com.osmanit.screenrecorder.recording

import java.nio.ByteBuffer

/**
 * Recognises when the screen being captured is blank because the foreground app set FLAG_SECURE (banking,
 * DRM video, password managers…). Android renders those windows as pure black on any mirror display, so a
 * frame that is almost entirely near-black is very likely blocked content rather than real UI — normal
 * screens practically never reach that fraction of exact black.
 *
 * This only reports the situation to the user; it does not, and cannot, defeat the protection.
 */
object SecureContentDetector {

    const val DEFAULT_LUMINANCE_THRESHOLD = 12
    const val DEFAULT_BLOCKED_FRACTION = 0.985

    fun isBlocked(nearBlackFraction: Double, threshold: Double = DEFAULT_BLOCKED_FRACTION): Boolean =
        nearBlackFraction >= threshold

    /** Fraction of pixels whose R, G and B are all at or below [luminanceThreshold], for an RGBA_8888 buffer. */
    fun nearBlackFraction(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
        luminanceThreshold: Int = DEFAULT_LUMINANCE_THRESHOLD,
    ): Double {
        if (width <= 0 || height <= 0) return 0.0
        var dark = 0
        var total = 0
        for (y in 0 until height) {
            var index = y * rowStride
            for (x in 0 until width) {
                val r = buffer.get(index).toInt() and 0xFF
                val g = buffer.get(index + 1).toInt() and 0xFF
                val b = buffer.get(index + 2).toInt() and 0xFF
                if (r <= luminanceThreshold && g <= luminanceThreshold && b <= luminanceThreshold) dark++
                total++
                index += pixelStride
            }
        }
        return if (total == 0) 0.0 else dark.toDouble() / total
    }
}

/**
 * Turns a stream of per-frame black fractions into a single "blocked content" signal. It waits for a few
 * blocked samples in a row so a momentary black frame (a video fade, an app launch) doesn't trigger it, and
 * fires [onFraction] true exactly once per monitor.
 */
class SecureContentMonitor(private val requiredHits: Int = 2) {

    private var hits = 0
    private var reported = false

    fun onFraction(fraction: Double): Boolean {
        if (reported) return false
        if (!SecureContentDetector.isBlocked(fraction)) {
            hits = 0
            return false
        }
        hits++
        if (hits < requiredHits) return false
        reported = true
        return true
    }
}
