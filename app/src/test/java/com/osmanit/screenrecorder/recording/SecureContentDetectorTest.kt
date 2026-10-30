package com.osmanit.screenrecorder.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class SecureContentDetectorTest {

    /** Builds an RGBA_8888 buffer with optional row padding; [black] rows are #000000, the rest are white. */
    private fun buffer(width: Int, height: Int, blackRows: Int, padding: Int = 0): ByteBuffer {
        val rowStride = width * 4 + padding
        val buf = ByteBuffer.allocate(rowStride * height)
        for (y in 0 until height) {
            val value = if (y < blackRows) 0 else 255
            for (x in 0 until width) {
                val i = y * rowStride + x * 4
                buf.put(i, value.toByte())
                buf.put(i + 1, value.toByte())
                buf.put(i + 2, value.toByte())
                buf.put(i + 3, 255.toByte())
            }
        }
        return buf
    }

    @Test
    fun allBlackIsFullyDark() {
        val fraction = SecureContentDetector.nearBlackFraction(buffer(4, 4, blackRows = 4), 4, 4, 16, 4)
        assertEquals(1.0, fraction, 0.0001)
        assertTrue(SecureContentDetector.isBlocked(fraction))
    }

    @Test
    fun brightScreenIsNotBlocked() {
        val fraction = SecureContentDetector.nearBlackFraction(buffer(4, 4, blackRows = 0), 4, 4, 16, 4)
        assertEquals(0.0, fraction, 0.0001)
        assertFalse(SecureContentDetector.isBlocked(fraction))
    }

    @Test
    fun mostlyDarkButRealContentIsNotBlocked() {
        // 3 of 4 rows black = 0.75, below the 0.985 threshold, so a dark video frame doesn't trigger
        val fraction = SecureContentDetector.nearBlackFraction(buffer(4, 4, blackRows = 3), 4, 4, 16, 4)
        assertEquals(0.75, fraction, 0.0001)
        assertFalse(SecureContentDetector.isBlocked(fraction))
    }

    @Test
    fun rowPaddingIsIgnored() {
        val fraction = SecureContentDetector.nearBlackFraction(buffer(4, 4, blackRows = 4, padding = 20), 4, 4, 36, 4)
        assertEquals(1.0, fraction, 0.0001)
    }

    @Test
    fun monitorFiresOnceAfterConsecutiveBlockedFrames() {
        val monitor = SecureContentMonitor(requiredHits = 2)
        assertFalse(monitor.onFraction(1.0))
        assertTrue(monitor.onFraction(1.0))
        // Already reported; never fires again
        assertFalse(monitor.onFraction(1.0))
    }

    @Test
    fun monitorResetsWhenScreenIsVisibleAgain() {
        val monitor = SecureContentMonitor(requiredHits = 2)
        assertFalse(monitor.onFraction(1.0))
        assertFalse(monitor.onFraction(0.1)) // screen came back, streak resets
        assertFalse(monitor.onFraction(1.0))
        assertTrue(monitor.onFraction(1.0))
    }
}
