package com.osmanit.screenrecorder.editor

import com.osmanit.screenrecorder.recording.VideoMath
import com.osmanit.screenrecorder.settings.VideoQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorMathTest {

    @Test
    fun resolutionOptions_onlyOffersSmallerSizes() {
        assertEquals(listOf(0, 1080, 720, 480), EditorMath.resolutionOptions(1440, 3200))
        assertEquals(listOf(0, 480), EditorMath.resolutionOptions(720, 1600))
        assertEquals(listOf(0), EditorMath.resolutionOptions(480, 854))
    }

    @Test
    fun originalQuality_keepsSourceBitrateAtSameSize() {
        assertEquals(12_000_000, EditorMath.videoBitrate(1080, 2400, 12_000_000, shortSide = 0, quality = null))
    }

    @Test
    fun originalQuality_scalesWithPixelCountWhenShrinking() {
        val bitrate = EditorMath.videoBitrate(1080, 2400, 12_000_000, shortSide = 540, quality = null)
        assertEquals(3_000_000, bitrate)
    }

    @Test
    fun originalQuality_neverDropsBelowMinimum() {
        assertEquals(VideoMath.MIN_BITRATE, EditorMath.videoBitrate(1080, 2400, 1_200_000, shortSide = 480, quality = null))
    }

    @Test
    fun chosenQuality_usesEstimate() {
        val low = EditorMath.videoBitrate(1080, 2400, 12_000_000, shortSide = 720, quality = VideoQuality.LOW)
        val high = EditorMath.videoBitrate(1080, 2400, 12_000_000, shortSide = 720, quality = VideoQuality.HIGH)
        assertTrue(low < high)
    }

    @Test
    fun estimatedBytes() {
        // 8 Mbps video + 128 kbps audio for 10 s
        assertEquals(10_160_000L, EditorMath.estimatedBytes(10_000, 8_000_000, withAudio = true))
        assertEquals(10_000_000L, EditorMath.estimatedBytes(10_000, 8_000_000, withAudio = false))
    }

    @Test
    fun clampRange_keepsMinimumLengthInsideVideo() {
        assertEquals(2_000L to 8_000L, EditorMath.clampRange(2_000, 8_000, 10_000))
        assertEquals(9_000L to 10_000L, EditorMath.clampRange(9_800, 12_000, 10_000))
        assertEquals(4_000L to 5_000L, EditorMath.clampRange(4_900, 5_000, 10_000))
        assertEquals(0L to 700L, EditorMath.clampRange(300, 500, 700))
    }

    @Test
    fun cropEdges_originalKeepsFrame() {
        assertEquals(null, EditorMath.cropEdges(1080, 2400, CropRatio.ORIGINAL))
    }

    @Test
    fun cropEdges_squareFromPortraitKeepsFullWidth() {
        val edges = EditorMath.cropEdges(1080, 2400, CropRatio.RATIO_1_1)!!
        assertEquals(-1f, edges.left, 0.0001f)
        assertEquals(1f, edges.right, 0.0001f)
        // 1080 of 2400 rows, so the window is 0.45 of the height either side of centre
        assertEquals(0.45f, edges.top, 0.0001f)
        assertEquals(-0.45f, edges.bottom, 0.0001f)
    }

    @Test
    fun cropEdges_widescreenFromPortraitIsBandOfFullWidth() {
        val edges = EditorMath.cropEdges(1080, 2400, CropRatio.RATIO_16_9)!!
        // 1080 x 607.5 out of 1080 x 2400
        assertEquals(1080f / (16f / 9f) / 2400f, edges.top, 0.0001f)
        assertEquals(1f, edges.right, 0.0001f)
    }

    @Test
    fun cropEdges_portraitFromLandscapeKeepsFullHeight() {
        val edges = EditorMath.cropEdges(2400, 1080, CropRatio.RATIO_9_16)!!
        assertEquals(-1f, edges.bottom, 0.0001f)
        assertEquals(1f, edges.top, 0.0001f)
        assertEquals(1080f * (9f / 16f) / 2400f, edges.right, 0.0001f)
    }

    @Test
    fun cropEdges_sameAspectCoversWholeFrame() {
        val edges = EditorMath.cropEdges(1920, 1080, CropRatio.RATIO_16_9)!!
        assertEquals(1f, edges.right, 0.0001f)
        assertEquals(1f, edges.top, 0.0001f)
    }

    @Test
    fun cropThenResize_keepsChosenResolutionForTheCroppedPicture() {
        val crop = EditorMath.cropEdges(1080, 2400, CropRatio.RATIO_16_9)
        val cropped = EditorMath.croppedSize(1080, 2400, crop)
        assertEquals(1080, cropped.width)
        assertTrue(cropped.height in 607..608)
        // 720p would mean scaling 608 rows up, so it is left alone; 480p shrinks it
        assertEquals(false, EditorMath.needsResize(1080, 2400, crop, 720))
        assertEquals(true, EditorMath.needsResize(1080, 2400, crop, 480))
        assertEquals(true, EditorMath.needsResize(1080, 2400, null, 720))
        assertEquals(false, EditorMath.needsResize(1080, 2400, null, 0))
    }

    @Test
    fun croppedBitrate_followsTheSmallerPicture() {
        val crop = EditorMath.cropEdges(1080, 2400, CropRatio.RATIO_1_1)
        val full = EditorMath.croppedVideoBitrate(1080, 2400, 12_000_000, null, 0, null)
        val square = EditorMath.croppedVideoBitrate(1080, 2400, 12_000_000, crop, 0, null)
        assertEquals(12_000_000, full)
        assertEquals(5_400_000, square)
    }
}
