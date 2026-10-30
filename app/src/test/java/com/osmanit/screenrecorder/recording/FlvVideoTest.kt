package com.osmanit.screenrecorder.recording

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FlvVideoTest {

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun reframesStartCodesAsLengthPrefixesBehindTheTagHeader() {
        // A 4-byte start code before an IDR slice, then a 3-byte one before a second NAL unit
        val annexB = bytes(0, 0, 0, 1, 0x65, 0x11, 0x22, 0, 0, 1, 0x06, 0x33)

        val packet = FlvVideo.avcPacket(annexB, isKeyFrame = true)

        assertArrayEquals(
            bytes(
                0x17, 0x01, 0, 0, 0,
                0, 0, 0, 3, 0x65, 0x11, 0x22,
                0, 0, 0, 2, 0x06, 0x33,
            ),
            packet,
        )
    }

    @Test
    fun marksInterFrames() {
        val packet = FlvVideo.avcPacket(bytes(0, 0, 0, 1, 0x41, 0x7F), isKeyFrame = false)

        assertArrayEquals(bytes(0x27, 0x01, 0, 0, 0, 0, 0, 0, 2, 0x41, 0x7F), packet)
    }

    @Test
    fun skipsEmptyNalUnitsBetweenBackToBackStartCodes() {
        val packet = FlvVideo.avcPacket(bytes(0, 0, 1, 0, 0, 0, 1, 0x41, 0x01), isKeyFrame = false)

        assertArrayEquals(bytes(0x27, 0x01, 0, 0, 0, 0, 0, 0, 2, 0x41, 0x01), packet)
    }

    @Test
    fun nothingToSendWithoutAStartCode() {
        assertNull(FlvVideo.avcPacket(bytes(0x41, 0x01, 0x02), isKeyFrame = false))
        assertNull(FlvVideo.avcPacket(ByteArray(0), isKeyFrame = false))
    }
}
