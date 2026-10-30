package com.osmanit.screenrecorder.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RtmpStreamerTest {

    @Test
    fun parseUrl_youtubeStandard() {
        val streamer = RtmpStreamer("rtmp://a.rtmp.youtube.com/live2", "abcd-1234-wxyz")
        val parsed = streamer.parseUrl(streamer.url, streamer.streamKey)

        assertFalse(parsed.isRtmps)
        assertEquals("a.rtmp.youtube.com", parsed.host)
        assertEquals(1935, parsed.port)
        assertEquals("live2", parsed.app)
        assertEquals("abcd-1234-wxyz", parsed.key)
        assertEquals("rtmp://a.rtmp.youtube.com:1935/live2", parsed.tcUrl)
    }

    @Test
    fun parseUrl_facebookRtmps() {
        val streamer = RtmpStreamer("rtmps://live-api-s.facebook.com:443/rtmp/", "fb_key_999")
        val parsed = streamer.parseUrl(streamer.url, streamer.streamKey)

        assertTrue(parsed.isRtmps)
        assertEquals("live-api-s.facebook.com", parsed.host)
        assertEquals(443, parsed.port)
        assertEquals("rtmp", parsed.app)
        assertEquals("fb_key_999", parsed.key)
    }

    @Test
    fun parseUrl_embeddedKey() {
        val streamer = RtmpStreamer("rtmp://192.168.1.50:1935/live/my_secret_stream", "")
        val parsed = streamer.parseUrl(streamer.url, streamer.streamKey)

        assertFalse(parsed.isRtmps)
        assertEquals("192.168.1.50", parsed.host)
        assertEquals(1935, parsed.port)
        assertEquals("live", parsed.app)
        assertEquals("my_secret_stream", parsed.key)
    }

    @Test
    fun parseUrl_twitch() {
        val streamer = RtmpStreamer("rtmp://live.twitch.tv/app", "live_twitch_key")
        val parsed = streamer.parseUrl(streamer.url, streamer.streamKey)

        assertFalse(parsed.isRtmps)
        assertEquals("live.twitch.tv", parsed.host)
        assertEquals(1935, parsed.port)
        assertEquals("app", parsed.app)
        assertEquals("live_twitch_key", parsed.key)
    }
}
