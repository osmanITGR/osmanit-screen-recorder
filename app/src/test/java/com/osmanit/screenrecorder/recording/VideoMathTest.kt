package com.osmanit.screenrecorder.recording

import com.osmanit.screenrecorder.settings.VideoCodec
import com.osmanit.screenrecorder.settings.VideoQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoMathTest {

    @Test
    fun portraitPhone_1080pKeepsFullWidth() {
        // The old code turned "1080p" on this screen into 486x1080
        assertEquals(VideoSize(1080, 2400), VideoMath.scaleToShortSide(1080, 2400, 1080))
    }

    @Test
    fun portraitPhone_720pScalesBothSides() {
        assertEquals(VideoSize(720, 1600), VideoMath.scaleToShortSide(1080, 2400, 720))
    }

    @Test
    fun landscape_usesShortSide() {
        assertEquals(VideoSize(1600, 720), VideoMath.scaleToShortSide(2400, 1080, 720))
    }

    @Test
    fun neverUpscales() {
        assertEquals(VideoSize(720, 1520), VideoMath.scaleToShortSide(720, 1520, 1440))
    }

    @Test
    fun nativeKeepsScreenSizeAligned() {
        assertEquals(VideoSize(1440, 3120), VideoMath.scaleToShortSide(1440, 3120, 0))
        assertEquals(VideoSize(1080, 2340), VideoMath.scaleToShortSide(1081, 2341, 0))
    }

    @Test
    fun alignmentRoundsDown() {
        val size = VideoMath.scaleToShortSide(1080, 2400, 480, alignment = 16)
        assertEquals(0, size.width % 16)
        assertEquals(0, size.height % 16)
        assertEquals(VideoSize(480, 1056), size)
    }

    @Test
    fun fallbackShortSides_startWithPreferredAndOnlyShrink() {
        assertEquals(listOf(1080, 720, 540, 480, 360), VideoMath.fallbackShortSides(1080))
        assertEquals(listOf(0, 1440, 1080, 720, 540, 480, 360), VideoMath.fallbackShortSides(0))
    }

    @Test
    fun bitrate_growsWithQualityAndFrameRate() {
        val low = VideoMath.estimateBitrate(1080, 2400, 30, VideoQuality.LOW, VideoCodec.H264)
        val high = VideoMath.estimateBitrate(1080, 2400, 30, VideoQuality.HIGH, VideoCodec.H264)
        val high60 = VideoMath.estimateBitrate(1080, 2400, 60, VideoQuality.HIGH, VideoCodec.H264)
        assertTrue(low < high)
        assertTrue(high < high60)
        assertTrue("60 fps should cost less than double", high60 < high * 2)
    }

    @Test
    fun bitrate_hevcIsSmaller() {
        val avc = VideoMath.estimateBitrate(1080, 2400, 30, VideoQuality.HIGH, VideoCodec.H264)
        val hevc = VideoMath.estimateBitrate(1080, 2400, 30, VideoQuality.HIGH, VideoCodec.HEVC)
        assertEquals(avc * 0.65, hevc.toDouble(), avc * 0.01)
    }

    @Test
    fun bitrate_isClamped() {
        assertEquals(VideoMath.MIN_BITRATE, VideoMath.estimateBitrate(100, 100, 24, VideoQuality.LOW, VideoCodec.HEVC))
        assertEquals(VideoMath.MAX_BITRATE, VideoMath.estimateBitrate(4000, 8000, 120, VideoQuality.ULTRA, VideoCodec.H264))
    }

    @Test
    fun megabytesPerMinute() {
        assertEquals(60.0, VideoMath.megabytesPerMinute(7_808_000, 192_000), 0.001)
    }
}
