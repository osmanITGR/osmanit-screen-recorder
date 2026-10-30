package com.osmanit.screenrecorder.recording

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioMathTest {

    @Test
    fun monoMicOnly_appliesGain() {
        val out = ShortArray(3)
        AudioMath.mix(shortArrayOf(100, -200, 300), 3, 2f, null, 0, 1f, out, 3, 1)
        assertArrayEquals(shortArrayOf(200, -400, 600), out)
    }

    @Test
    fun micIsSpreadAcrossStereoAndAddedToInternal() {
        val out = ShortArray(4)
        AudioMath.mix(
            mic = shortArrayOf(10, 20), micFrames = 2, micGain = 1f,
            internal = shortArrayOf(1, 2, 3, 4), internalFrames = 2, internalGain = 1f,
            out = out, frames = 2, outChannels = 2,
        )
        assertArrayEquals(shortArrayOf(11, 12, 23, 24), out)
    }

    @Test
    fun sumIsClipped() {
        val out = ShortArray(2)
        AudioMath.mix(
            shortArrayOf(30000, -30000), 2, 1f,
            shortArrayOf(30000, -30000), 2, 1f,
            out, 2, 1,
        )
        assertArrayEquals(shortArrayOf(Short.MAX_VALUE, Short.MIN_VALUE), out)
    }

    @Test
    fun shortSecondaryIsPaddedWithSilence() {
        val out = ShortArray(6)
        AudioMath.mix(
            shortArrayOf(5, 5, 5), 3, 1f,
            shortArrayOf(1, 1, 0, 0, 0, 0), 1, 1f,
            out, 3, 2,
        )
        assertArrayEquals(shortArrayOf(6, 6, 5, 5, 5, 5), out)
    }

    @Test
    fun internalOnly() {
        val out = ShortArray(2)
        AudioMath.mix(null, 0, 1f, shortArrayOf(1000, -1000), 1, 0.5f, out, 1, 2)
        assertArrayEquals(shortArrayOf(500, -500), out)
    }

    @Test
    fun gainFromPercent() {
        assertEquals(1.5f, AudioMath.gainFromPercent(150), 0f)
        assertEquals(0f, AudioMath.gainFromPercent(-10), 0f)
    }
}
