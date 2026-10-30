package com.osmanit.screenrecorder.recording

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RtmpProtocolTest {

    private fun ByteArrayOutputStream.u8(v: Int) = write(v and 0xFF)
    private fun ByteArrayOutputStream.u16(v: Int) { u8(v shr 8); u8(v) }
    private fun ByteArrayOutputStream.u24(v: Int) { u8(v shr 16); u8(v shr 8); u8(v) }
    private fun ByteArrayOutputStream.u32(v: Long) { u8((v shr 24).toInt()); u8((v shr 16).toInt()); u8((v shr 8).toInt()); u8(v.toInt()) }
    private fun ByteArrayOutputStream.str(s: String) { u8(0x02); u16(s.length); write(s.toByteArray()) }
    private fun ByteArrayOutputStream.num(d: Double) { u8(0x00); u32(java.lang.Double.doubleToRawLongBits(d) ushr 32); u32(java.lang.Double.doubleToRawLongBits(d) and 0xFFFFFFFFL) }
    private fun ByteArrayOutputStream.nul() = u8(0x05)
    private fun ByteArrayOutputStream.key(s: String) { u16(s.length); write(s.toByteArray()) }
    private fun ByteArrayOutputStream.objectEnd() { u16(0); u8(0x09) }

    /** Writes [payload] as one message, split into chunks of [chunkSize]. */
    private fun ByteArrayOutputStream.message(csid: Int, type: Int, streamId: Int, payload: ByteArray, chunkSize: Int = 128, timestamp: Int = 0) {
        val extended = timestamp >= 0xFFFFFF
        u8(csid)
        u24(if (extended) 0xFFFFFF else timestamp)
        u24(payload.size)
        u8(type)
        u8(streamId); u8(0); u8(0); u8(0)
        if (extended) u32(timestamp.toLong())
        var offset = 0
        while (offset < payload.size || (payload.isEmpty() && offset == 0)) {
            if (offset > 0) {
                u8(0xC0 or csid)
                if (extended) u32(timestamp.toLong())
            }
            val n = minOf(chunkSize, payload.size - offset)
            write(payload, offset, n)
            offset += n
            if (payload.isEmpty()) break
        }
    }

    @Test
    fun readsMessageSplitOverSeveralChunks() {
        val payload = ByteArray(300) { it.toByte() }
        val wire = ByteArrayOutputStream().apply { message(3, 20, 0, payload) }.toByteArray()

        val message = RtmpMessageReader(ByteArrayInputStream(wire)).read()

        assertEquals(20, message.type)
        assertArrayEquals(payload, message.payload)
    }

    @Test
    fun followsServerChunkSizeChange() {
        val big = ByteArray(500) { (it * 3).toByte() }
        val wire = ByteArrayOutputStream().apply {
            message(2, 1, 0, ByteArrayOutputStream().apply { u32(4096) }.toByteArray())
            message(3, 20, 0, big, chunkSize = 4096)
        }.toByteArray()
        val reader = RtmpMessageReader(ByteArrayInputStream(wire))

        assertEquals(1, reader.read().type)
        assertArrayEquals(big, reader.read().payload)
    }

    @Test
    fun readsExtendedTimestampOnEveryChunk() {
        val payload = ByteArray(200) { 9 }
        val wire = ByteArrayOutputStream().apply { message(4, 8, 1, payload, timestamp = 0x1000000) }.toByteArray()

        val message = RtmpMessageReader(ByteArrayInputStream(wire)).read()

        assertEquals(1, message.streamId)
        assertEquals(0x1000000L, message.timestamp)
        assertArrayEquals(payload, message.payload)
    }

    @Test
    fun timestampDeltasAddUpAcrossHeaderFormats() {
        val wire = ByteArrayOutputStream().apply {
            message(4, 9, 1, byteArrayOf(1), timestamp = 1000)
            // Format 1 header: only a delta, length and type
            u8(0x40 or 4); u24(40); u24(1); u8(9); write(2)
            // Format 2 header: only a delta
            u8(0x80 or 4); u24(33); write(3)
            // Format 3 header: a new message that reuses the previous delta
            u8(0xC0 or 4); write(4)
        }.toByteArray()
        val reader = RtmpMessageReader(ByteArrayInputStream(wire))

        assertEquals(listOf(1000L, 1040L, 1073L, 1106L), List(4) { reader.read().timestamp })
    }

    @Test
    fun interleavedChunkStreamsStayApart() {
        val a = ByteArray(200) { 1 }
        val b = ByteArray(10) { 2 }
        val wire = ByteArrayOutputStream().apply {
            // First chunk of message A, a complete message B, then the rest of A
            u8(3); u24(0); u24(a.size); u8(20); u8(0); u8(0); u8(0); u8(0); write(a, 0, 128)
            message(4, 8, 1, b)
            u8(0xC3); write(a, 128, 72)
        }.toByteArray()
        val reader = RtmpMessageReader(ByteArrayInputStream(wire))

        val first = reader.read()
        val second = reader.read()

        assertArrayEquals(b, first.payload)
        assertArrayEquals(a, second.payload)
    }

    @Test(expected = EOFException::class)
    fun endOfConnectionIsReported() {
        RtmpMessageReader(ByteArrayInputStream(byteArrayOf(0x03, 0, 0))).read()
    }

    @Test
    fun amfCreateStreamResultKeepsNullInPlace() {
        val payload = ByteArrayOutputStream().apply { str("_result"); num(4.0); nul(); num(1.0) }.toByteArray()

        val values = Amf0.readAll(payload)

        assertEquals(listOf("_result", 4.0, null, 1.0), values)
    }

    @Test
    fun amfOnStatusExposesCode() {
        val payload = ByteArrayOutputStream().apply {
            str("onStatus"); num(0.0); nul()
            u8(0x03)
            key("level"); str("error")
            key("code"); str("NetStream.Publish.BadName")
            key("description"); str("Stream name in use")
            objectEnd()
        }.toByteArray()

        val values = Amf0.readAll(payload)
        val info = values[3] as Map<*, *>

        assertEquals("onStatus", values[0])
        assertEquals("NetStream.Publish.BadName", info["code"])
        assertEquals("error", info["level"])
    }

    @Test
    fun amfTruncatedMessageYieldsWhatWasComplete() {
        val full = ByteArrayOutputStream().apply { str("_result"); num(1.0) }.toByteArray()

        val values = Amf0.readAll(full.copyOf(full.size - 3))

        assertEquals(listOf<Any?>("_result"), values)
        assertTrue(Amf0.readAll(ByteArray(0)).isEmpty())
        assertNull(Amf0.readAll(byteArrayOf(0x05)).single())
    }

    @Test
    fun amfRefusesHostileNestingAndCounts() {
        // 1,000 nested objects would overflow the stack of an unguarded recursive reader
        val deep = ByteArray(1000 * 3) { if (it % 3 == 0) 0x03 else 0 }.let { nest ->
            ByteArrayOutputStream().apply { str("onStatus"); write(nest) }.toByteArray()
        }
        assertEquals(listOf<Any?>("onStatus"), Amf0.readAll(deep))

        // A strict array claiming four billion entries must not be allocated
        val huge = ByteArrayOutputStream().apply { str("_result"); u8(0x0A); u32(0xFFFFFFF0L) }.toByteArray()
        assertEquals(listOf<Any?>("_result"), Amf0.readAll(huge))
    }

    @Test(expected = java.io.IOException::class)
    fun tooManyChunkStreamsIsAnError() {
        val wire = ByteArrayOutputStream().apply {
            // Each message is left unfinished on its own chunk stream id (csid 2..63, then two-byte ids)
            for (csid in 0 until 70) {
                if (csid + 2 < 64) u8(csid + 2) else { u8(0); u8(csid + 2 - 64) }
                u24(0); u24(1000); u8(20); u8(0); u8(0); u8(0); u8(0)
                write(ByteArray(128))
            }
        }.toByteArray()
        RtmpMessageReader(ByteArrayInputStream(wire)).read()
    }

    @Test
    fun parameterSetsFromSeparateCsdBuffers() {
        val sps = byteArrayOf(0x67, 0x42, 0x00, 0x1F)
        val pps = byteArrayOf(0x68, 0xCE.toByte(), 0x3C)
        val sets = RtmpStreamer.parameterSets(byteArrayOf(0, 0, 0, 1) + sps, byteArrayOf(0, 0, 0, 1) + pps)!!
        assertArrayEquals(sps, sets.first)
        assertArrayEquals(pps, sets.second)
    }

    @Test
    fun parameterSetsBothInCsd0() {
        val sps = byteArrayOf(0x67, 0x64, 0x00, 0x28, 0x01)
        val pps = byteArrayOf(0x68, 0xEE.toByte(), 0x3C, 0x80.toByte())
        val sets = RtmpStreamer.parameterSets(byteArrayOf(0, 0, 0, 1) + sps + byteArrayOf(0, 0, 1) + pps, null)!!
        assertArrayEquals(sps, sets.first)
        assertArrayEquals(pps, sets.second)
    }

    @Test
    fun parameterSetsWithoutStartCodes() {
        val sps = byteArrayOf(0x67, 0x42, 0x00, 0x1F)
        val pps = byteArrayOf(0x68, 0xCE.toByte())
        val sets = RtmpStreamer.parameterSets(sps, pps)!!
        assertArrayEquals(sps, sets.first)
        assertArrayEquals(pps, sets.second)
        assertNull(RtmpStreamer.parameterSets(sps, null))
    }
}
