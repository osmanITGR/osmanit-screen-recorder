package com.osmanit.screenrecorder.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FacebookLiveTest {

    @Test
    fun splitsSecureStreamUrlIntoServerAndKey() {
        val endpoint = FacebookLive.splitStreamUrl("rtmps://live-api-s.facebook.com:443/rtmp/FB-1234567890-0-AbCdEf?s_bl=1&s_sw=0&a=XyZ")

        assertEquals("rtmps://live-api-s.facebook.com:443/rtmp/", endpoint?.serverUrl)
        assertEquals("FB-1234567890-0-AbCdEf?s_bl=1&s_sw=0&a=XyZ", endpoint?.streamKey)
    }

    @Test
    fun plainRtmpUrlSplitsTheSameWay() {
        val endpoint = FacebookLive.splitStreamUrl("rtmp://live-api-s.facebook.com:80/rtmp/12345?s_ps=1")

        assertEquals("rtmp://live-api-s.facebook.com:80/rtmp/", endpoint?.serverUrl)
        assertEquals("12345?s_ps=1", endpoint?.streamKey)
    }

    @Test
    fun urlWithoutKeyIsRejected() {
        assertNull(FacebookLive.splitStreamUrl("rtmps://live-api-s.facebook.com:443/rtmp/"))
        assertNull(FacebookLive.splitStreamUrl(""))
    }
}
