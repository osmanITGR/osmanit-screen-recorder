package com.osmanit.screenrecorder.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GifPaletteTest {

    private fun rgb(index: Int) = GifEncoder.PALETTE[index].let { Triple((it shr 16) and 0xFF, (it shr 8) and 0xFF, it and 0xFF) }

    private fun error(r: Int, g: Int, b: Int): Int {
        val (pr, pg, pb) = rgb(GifEncoder.paletteIndex(r, g, b))
        return (r - pr) * (r - pr) + (g - pg) * (g - pg) + (b - pb) * (b - pb)
    }

    @Test
    fun midGraysUseTheGrayRampInsteadOfBanding() {
        // #808080 sits between the cube's 102 and 153 levels; the ramp has a step within 4 of it
        val index = GifEncoder.paletteIndex(128, 128, 128)
        assertTrue("expected a gray-ramp entry, got $index", index >= 216)
        assertTrue(error(128, 128, 128) <= 3 * 4 * 4)
    }

    @Test
    fun everyGrayLevelStaysClose() {
        for (v in 0..255) assertTrue("gray $v", error(v, v, v) <= 3 * 4 * 4)
    }

    @Test
    fun saturatedColorsStayInTheCube() {
        assertEquals(5 * 36, GifEncoder.paletteIndex(255, 0, 0))
        assertEquals(5 * 6, GifEncoder.paletteIndex(0, 255, 0))
        assertEquals(5, GifEncoder.paletteIndex(0, 0, 255))
    }

    @Test
    fun pickedEntryIsNeverWorseThanThePlainCube() {
        for (r in 0..255 step 17) for (g in 0..255 step 17) for (b in 0..255 step 17) {
            val cube = ((r * 5 + 127) / 255) * 36 + ((g * 5 + 127) / 255) * 6 + (b * 5 + 127) / 255
            val (cr, cg, cb) = rgb(cube)
            val cubeError = (r - cr) * (r - cr) + (g - cg) * (g - cg) + (b - cb) * (b - cb)
            assertTrue(error(r, g, b) <= cubeError)
        }
    }

    @Test
    fun frameDelaysAddUpToRealTime() {
        val delays = List(96) { GifExporter.frameDelayMs(it, 125) }
        assertEquals(setOf(120, 130), delays.toSet())
        // 96 frames of 125 ms = 12 s; rounding each to 120 ms would have lost almost half a second
        assertEquals(12_000, delays.sum())
    }
}
