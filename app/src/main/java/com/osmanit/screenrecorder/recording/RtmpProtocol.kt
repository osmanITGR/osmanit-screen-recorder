package com.osmanit.screenrecorder.recording

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import kotlin.math.min

/** One complete RTMP message, reassembled from its chunks. */
class RtmpMessage(val type: Int, val streamId: Int, val timestamp: Long, val payload: ByteArray) {
    companion object {
        const val TYPE_SET_CHUNK_SIZE = 1
        const val TYPE_ACKNOWLEDGEMENT = 3
        const val TYPE_USER_CONTROL = 4
        const val TYPE_WINDOW_ACK_SIZE = 5
        const val TYPE_SET_PEER_BANDWIDTH = 6
        const val TYPE_COMMAND_AMF0 = 20
    }
}

/**
 * Reads the server's side of an RTMP connection: chunk headers of all four formats, chunk-size changes and message
 * reassembly. The streamer only needs the server's replies (connect, createStream and publish results, pings), so
 * this stays small, but it has to be right about chunking or a reply split over several chunks would be misread.
 */
class RtmpMessageReader(private val input: InputStream) {

    private class ChunkStream {
        var type = 0
        var length = 0
        var streamId = 0
        var timestamp = 0L
        var delta = 0L
        var extendedTimestamp = false
        var pending: ByteArrayOutputStream? = null
        var remaining = 0
    }

    private var chunkSize = DEFAULT_CHUNK_SIZE
    private val streams = HashMap<Int, ChunkStream>()

    /** Blocks until a whole message has arrived. Throws [IOException] when the connection ends. */
    fun read(): RtmpMessage {
        while (true) {
            val first = readByte()
            val format = first shr 6
            var csid = first and 0x3F
            if (csid == 0) {
                csid = 64 + readByte()
            } else if (csid == 1) {
                csid = 64 + readByte() + (readByte() shl 8)
            }
            // Each chunk stream can hold a partly received message, so a server opening thousands could exhaust memory
            if (csid !in streams && streams.size >= MAX_CHUNK_STREAMS) throw IOException("Too many RTMP chunk streams")
            val stream = streams.getOrPut(csid) { ChunkStream() }

            var field = 0
            if (format <= 2) {
                field = readInt24()
                if (format <= 1) {
                    stream.length = readInt24()
                    stream.type = readByte()
                    if (stream.length !in 0..MAX_MESSAGE_BYTES) throw IOException("Unreasonable RTMP message size ${stream.length}")
                }
                if (format == 0) stream.streamId = readInt32LittleEndian()
                stream.extendedTimestamp = field == 0xFFFFFF
            }
            // A timestamp too big for 24 bits is sent in 4 more bytes, repeated on every chunk of that message
            val extended = if (stream.extendedTimestamp) readInt32Unsigned() else 0L
            if (format <= 2) {
                val value = if (stream.extendedTimestamp) extended else field.toLong()
                if (format == 0) {
                    stream.timestamp = value
                    stream.delta = 0
                } else {
                    stream.delta = value
                    stream.timestamp += value
                }
            } else if (stream.pending == null) {
                stream.timestamp += stream.delta // a new message that reuses the previous header
            }

            val pending = stream.pending ?: ByteArrayOutputStream().also {
                stream.pending = it
                stream.remaining = stream.length
            }
            val count = min(chunkSize, stream.remaining)
            if (count > 0) pending.write(readFully(count))
            stream.remaining -= count
            if (stream.remaining > 0) continue

            stream.pending = null
            val payload = pending.toByteArray()
            if (stream.type == RtmpMessage.TYPE_SET_CHUNK_SIZE && payload.size >= 4) {
                chunkSize = (readInt32(payload, 0) and 0x7FFFFFFF).coerceAtLeast(1)
            }
            return RtmpMessage(stream.type, stream.streamId, stream.timestamp, payload)
        }
    }

    private fun readByte(): Int {
        val value = input.read()
        if (value < 0) throw EOFException("RTMP connection closed")
        return value
    }

    private fun readInt24(): Int = (readByte() shl 16) or (readByte() shl 8) or readByte()

    private fun readInt32LittleEndian(): Int = readByte() or (readByte() shl 8) or (readByte() shl 16) or (readByte() shl 24)

    private fun readInt32Unsigned(): Long = readInt32(readFully(4), 0).toLong() and 0xFFFFFFFFL

    private fun readFully(count: Int): ByteArray {
        val bytes = ByteArray(count)
        var done = 0
        while (done < count) {
            val n = input.read(bytes, done, count - done)
            if (n < 0) throw EOFException("RTMP connection closed")
            done += n
        }
        return bytes
    }

    companion object {
        const val DEFAULT_CHUNK_SIZE = 128
        private const val MAX_MESSAGE_BYTES = 16 * 1024 * 1024
        private const val MAX_CHUNK_STREAMS = 64

        fun readInt32(bytes: ByteArray, offset: Int): Int =
            ((bytes[offset].toInt() and 0xFF) shl 24) or ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 8) or (bytes[offset + 3].toInt() and 0xFF)
    }
}

/** Just enough AMF0 decoding to read command replies: numbers, booleans, strings, objects and arrays. */
object Amf0 {

    /** Decodes the values in [payload]; stops quietly at a type it doesn't know instead of guessing. */
    fun readAll(payload: ByteArray): List<Any?> {
        val values = ArrayList<Any?>()
        val cursor = Cursor(payload)
        try {
            // AMF null is kept as a null entry so a command's arguments stay at their positions
            while (cursor.hasMore()) values.add(readValue(cursor, depth = 0))
        } catch (e: IndexOutOfBoundsException) {
            // A truncated message still yields whatever was complete
        } catch (e: UnsupportedAmfType) {
        }
        return values
    }

    private class UnsupportedAmfType : Exception()

    private class Cursor(val bytes: ByteArray) {
        var pos = 0
        fun hasMore() = pos < bytes.size
        fun u8() = bytes[pos++].toInt() and 0xFF
        fun u16() = (u8() shl 8) or u8()
        fun u32() = (u16().toLong() shl 16) or u16().toLong()
        fun string(length: Int): String = String(bytes, pos, length, Charsets.UTF_8).also { pos += length }
    }

    // The data comes from a server, so nothing in it may decide how deep to recurse or how much to allocate:
    // either could take the app down (stack overflow, out of memory) from a malformed or hostile reply
    private const val MAX_DEPTH = 16

    private fun readValue(c: Cursor, depth: Int): Any? {
        if (depth > MAX_DEPTH) throw UnsupportedAmfType()
        return when (c.u8()) {
            0x00 -> java.lang.Double.longBitsToDouble((c.u32() shl 32) or c.u32())
            0x01 -> c.u8() != 0
            0x02 -> c.string(c.u16())
            0x03 -> readProperties(c, depth)
            0x05, 0x06 -> null
            0x08 -> {
                c.u32()
                readProperties(c, depth)
            }
            0x0A -> {
                val count = c.u32()
                // Every element takes at least one byte, so a larger count can only be a lie
                if (count > c.bytes.size - c.pos) throw UnsupportedAmfType()
                List(count.toInt()) { readValue(c, depth + 1) }
            }
            else -> throw UnsupportedAmfType()
        }
    }

    private fun readProperties(c: Cursor, depth: Int): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        while (true) {
            val length = c.u16()
            if (length == 0 && c.bytes[c.pos].toInt() == 0x09) {
                c.pos++
                return map
            }
            val key = c.string(length)
            map[key] = readValue(c, depth + 1)
        }
    }
}

/** FLV video tags carrying H.264, built in one allocation per frame since the stream sends dozens a second. */
object FlvVideo {

    /**
     * Re-frames an encoder's Annex B output (NAL units behind 00 00 01 / 00 00 00 01 start codes) as the 4-byte length
     * prefixes FLV expects, behind the 5-byte AVC video tag header. Null when there is no NAL unit in it.
     */
    fun avcPacket(annexB: ByteArray, isKeyFrame: Boolean): ByteArray? {
        val starts = ArrayList<Int>()
        val ends = ArrayList<Int>()
        var payloadStart = -1
        var i = 0
        while (i <= annexB.size - 3) {
            val code = startCodeLength(annexB, i)
            if (code == 0) {
                i++
                continue
            }
            if (payloadStart >= 0) {
                starts += payloadStart
                ends += i
            }
            payloadStart = i + code
            i += code
        }
        if (payloadStart >= 0) {
            starts += payloadStart
            ends += annexB.size
        }

        var size = HEADER_SIZE
        for (k in starts.indices) if (ends[k] > starts[k]) size += 4 + ends[k] - starts[k]
        if (size == HEADER_SIZE) return null

        val packet = ByteArray(size)
        packet[0] = (if (isKeyFrame) 0x17 else 0x27).toByte() // frame type (1 key / 2 inter) | codec 7 (AVC)
        packet[1] = 0x01 // AVC NALU; bytes 2..4 stay 0: composition time offset (no B-frames)
        var pos = HEADER_SIZE
        for (k in starts.indices) {
            val length = ends[k] - starts[k]
            if (length <= 0) continue
            packet[pos] = (length ushr 24).toByte()
            packet[pos + 1] = (length ushr 16).toByte()
            packet[pos + 2] = (length ushr 8).toByte()
            packet[pos + 3] = length.toByte()
            System.arraycopy(annexB, starts[k], packet, pos + 4, length)
            pos += 4 + length
        }
        return packet
    }

    private const val HEADER_SIZE = 5

    private fun startCodeLength(b: ByteArray, i: Int): Int = when {
        i + 3 < b.size && b[i] == ZERO && b[i + 1] == ZERO && b[i + 2] == ZERO && b[i + 3] == ONE -> 4
        i + 2 < b.size && b[i] == ZERO && b[i + 1] == ZERO && b[i + 2] == ONE -> 3
        else -> 0
    }

    private const val ZERO: Byte = 0
    private const val ONE: Byte = 1
}
