package com.osmanit.screenrecorder.editor

import java.io.ByteArrayOutputStream
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class GifLzwTest {

    @Test
    fun roundTripsPatternedData() = assertRoundTrip(patterned(60_000, seed = 1))

    @Test
    fun roundTripsNoisyDataThatFillsTheDictionaryRepeatedly() = assertRoundTrip(noisy(120_000, seed = 2))

    @Test
    fun roundTripsFlatData() = assertRoundTrip(ByteArray(20_000) { 7 })

    @Test
    fun roundTripsSinglePixel() = assertRoundTrip(byteArrayOf(5))

    private fun assertRoundTrip(pixels: ByteArray) {
        val out = ByteArrayOutputStream()
        GifEncoder().writeLzw(pixels, 8, out)
        assertArrayEquals(pixels, decode(out.toByteArray(), pixels.size))
    }

    private fun patterned(size: Int, seed: Int): ByteArray {
        val random = Random(seed)
        return ByteArray(size) { i -> if (random.nextInt(10) == 0) random.nextInt(216).toByte() else ((i / 7) % 216).toByte() }
    }

    private fun noisy(size: Int, seed: Int): ByteArray {
        val random = Random(seed)
        return ByteArray(size) { random.nextInt(216).toByte() }
    }

    /** Reference GIF LZW decoder: the code width grows when the table is full, one entry behind the encoder. */
    private fun decode(stream: ByteArray, expectedSize: Int): ByteArray {
        val minCodeSize = stream[0].toInt()
        var pos = 1
        val data = ByteArrayOutputStream()
        while (true) {
            val len = stream[pos++].toInt() and 0xFF
            if (len == 0) break
            data.write(stream, pos, len)
            pos += len
        }
        val bytes = data.toByteArray()
        val clear = 1 shl minCodeSize
        val eoi = clear + 1

        val prefix = IntArray(4096)
        val suffix = ByteArray(4096)
        val out = ByteArrayOutputStream()
        var codeSize = minCodeSize + 1
        var next = eoi + 1
        var prev = -1
        var bitPos = 0

        fun expand(code: Int): ByteArray {
            val tmp = ArrayList<Byte>()
            var c = code
            while (c >= clear) {
                tmp.add(suffix[c])
                c = prefix[c]
            }
            tmp.add(c.toByte())
            return tmp.reversed().toByteArray()
        }

        while (bitPos + codeSize <= bytes.size * 8) {
            var code = 0
            for (i in 0 until codeSize) {
                val bit = (bytes[(bitPos + i) / 8].toInt() shr ((bitPos + i) % 8)) and 1
                code = code or (bit shl i)
            }
            bitPos += codeSize
            if (code == eoi) break
            if (code == clear) {
                codeSize = minCodeSize + 1
                next = eoi + 1
                prev = -1
                continue
            }
            val entry = when {
                prev == -1 -> expand(code)
                code < next -> expand(code)
                else -> expand(prev) + expand(prev)[0]
            }
            out.write(entry)
            if (prev != -1 && next < 4096) {
                prefix[next] = prev
                suffix[next] = entry[0]
                next++
            }
            if (next == (1 shl codeSize) && codeSize < 12) codeSize++
            prev = code
        }
        val result = out.toByteArray()
        check(result.size >= expectedSize || result.isEmpty()) { "decoded ${result.size} of $expectedSize" }
        return result
    }
}
