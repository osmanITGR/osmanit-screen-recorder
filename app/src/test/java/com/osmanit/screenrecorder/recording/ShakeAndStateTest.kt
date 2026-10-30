package com.osmanit.screenrecorder.recording

import com.osmanit.screenrecorder.util.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ShakeAndStateTest {

    @Test
    fun threeStrongPeaksWithinWindowAreAShake() {
        val counter = ShakeCounter()
        assertFalse(counter.onSample(3f, 0))
        assertFalse(counter.onSample(3f, 200))
        assertTrue(counter.onSample(3f, 400))
    }

    @Test
    fun gentleMovementAndSlowPeaksAreIgnored() {
        val counter = ShakeCounter()
        repeat(10) { assertFalse(counter.onSample(1.5f, it * 100L)) }
        assertFalse(counter.onSample(3f, 0))
        assertFalse(counter.onSample(3f, 1_500))
        assertFalse(counter.onSample(3f, 3_000))
    }

    @Test
    fun samplesOfTheSamePeakCountOnce() {
        val counter = ShakeCounter()
        assertFalse(counter.onSample(3f, 0))
        assertFalse(counter.onSample(3f, 20))
        assertFalse(counter.onSample(3f, 40))
        assertFalse(counter.onSample(3f, 300))
        assertTrue(counter.onSample(3f, 600))
    }

    @Test
    fun recordingElapsedExcludesPauses() {
        val started = RecorderState.Recording(startedAtMs = 1_000)
        assertEquals(4_000L, started.elapsedMs(5_000))
        val paused = started.pausedAt(5_000)
        assertEquals(4_000L, paused.elapsedMs(9_000))
        val resumed = paused.resumedAt(9_000)
        assertEquals(5_000L, resumed.elapsedMs(10_000))
        assertEquals(resumed, resumed.resumedAt(20_000))
    }

    @Test
    fun formatDuration() {
        assertEquals("00:00", Format.duration(0, Locale.US))
        assertEquals("05:09", Format.duration(309_999, Locale.US))
        assertEquals("1:05:09", Format.duration(3_909_000, Locale.US))
    }

    @Test
    fun formatSize() {
        assertEquals("512 KB", Format.size(512 * 1024, Locale.US))
        assertEquals("12.5 MB", Format.size(12L * 1024 * 1024 + 512 * 1024, Locale.US))
        assertEquals("2.00 GB", Format.size(2L * 1024 * 1024 * 1024, Locale.US))
        assertEquals("1 KB", Format.size(10, Locale.US))
    }
}
