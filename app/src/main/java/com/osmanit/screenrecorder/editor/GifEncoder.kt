package com.osmanit.screenrecorder.editor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.graphics.scale
import com.osmanit.screenrecorder.recording.MediaKind
import com.osmanit.screenrecorder.recording.OutputFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Self-contained, lightweight GIF encoder for animated GIFs with 256-color palette and LZW compression.
 */
class GifEncoder {

    fun encode(bitmaps: List<Bitmap>, delayMs: Int, out: OutputStream) {
        if (bitmaps.isEmpty()) return
        begin(bitmaps.first().width, bitmaps.first().height, out)
        for (bitmap in bitmaps) addFrame(bitmap, delayMs, out)
        finish(out)
    }

    /** Streaming use: [begin], then [addFrame] for each frame (all the same size), then [finish]. */
    fun begin(width: Int, height: Int, out: OutputStream) {
        // Header: GIF89a
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))

        // Logical Screen Descriptor
        writeShort(out, width)
        writeShort(out, height)
        // The palette is the same for every frame, so it is written once as the global table rather than per frame
        out.write(0xF7) // global color table, 8 bits color resolution, 256 entries
        out.write(0)    // background color index
        out.write(0)    // pixel aspect ratio
        for (color in PALETTE) {
            out.write((color shr 16) and 0xFF)
            out.write((color shr 8) and 0xFF)
            out.write(color and 0xFF)
        }

        // Application Extension: Netscape 2.0 (for infinite looping)
        out.write(0x21) // Extension Introducer
        out.write(0xFF) // Application Extension Label
        out.write(11)   // Block Size
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(3)    // Sub-block length
        out.write(1)    // Sub-block ID (loop count)
        writeShort(out, 0) // 0 = Loop infinitely
        out.write(0)    // Block Terminator
    }

    fun finish(out: OutputStream) {
        // Trailer
        out.write(0x3B)
        out.flush()
    }

    fun addFrame(bitmap: Bitmap, delayMs: Int, out: OutputStream) {
        val delayCentiseconds = max(1, delayMs / 10)
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val indexedPixels = ByteArray(pixels.size)
        for (i in pixels.indices) {
            val p = pixels[i]
            indexedPixels[i] = paletteIndex((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF).toByte()
        }

        // Graphic Control Extension
        out.write(0x21) // Extension Introducer
        out.write(0xF9) // Graphic Control Label
        out.write(4)    // Block Size
        out.write(0)    // Packed fields (no transparency, disposal method 0)
        writeShort(out, delayCentiseconds)
        out.write(0)    // Transparent color index
        out.write(0)    // Block Terminator

        // Image Descriptor
        out.write(0x2C) // Image Separator
        writeShort(out, 0) // Left
        writeShort(out, 0) // Top
        writeShort(out, width)
        writeShort(out, height)
        out.write(0x00) // no local color table: the global one applies

        // Image Data: LZW compressed
        writeLzw(indexedPixels, 8, out)
    }

    companion object {
        private const val CUBE_LEVELS = 6
        private const val CUBE_SIZE = CUBE_LEVELS * CUBE_LEVELS * CUBE_LEVELS
        private const val GRAY_LEVELS = 256 - CUBE_SIZE

        /** A 6x6x6 color cube followed by a 40-step gray ramp. */
        internal val PALETTE = IntArray(256).also { palette ->
            var idx = 0
            for (r in 0 until CUBE_LEVELS) {
                for (g in 0 until CUBE_LEVELS) {
                    for (b in 0 until CUBE_LEVELS) {
                        palette[idx++] = ((r * 255 / 5) shl 16) or ((g * 255 / 5) shl 8) or (b * 255 / 5)
                    }
                }
            }
            for (gray in 0 until GRAY_LEVELS) {
                val v = gray * 255 / (GRAY_LEVELS - 1)
                palette[idx++] = (v shl 16) or (v shl 8) or v
            }
        }

        /**
         * Closest palette entry. The cube has only six levels per channel, so the grays that make up most screen
         * content (text, backgrounds, dark themes) would band badly; near-neutral colours use the finer gray ramp.
         */
        internal fun paletteIndex(r: Int, g: Int, b: Int): Int {
            val ri = (r * 5 + 127) / 255
            val gi = (g * 5 + 127) / 255
            val bi = (b * 5 + 127) / 255
            val cubeError = square(r - ri * 51) + square(g - gi * 51) + square(b - bi * 51)

            val level = ((r + g + b) * (GRAY_LEVELS - 1) + 382) / 765
            val v = level * 255 / (GRAY_LEVELS - 1)
            val grayError = square(r - v) + square(g - v) + square(b - v)

            return if (grayError < cubeError) CUBE_SIZE + level else ri * 36 + gi * 6 + bi
        }

        private fun square(x: Int) = x * x
    }

    internal fun writeLzw(indexedPixels: ByteArray, minCodeSize: Int, out: OutputStream) {
        val clearCode = 1 shl minCodeSize
        val eoiCode = clearCode + 1
        var codeSize = minCodeSize + 1
        var maxCode = (1 shl codeSize) - 1
        var nextCode = eoiCode + 1

        val dict = HashMap<Int, Int>()
        fun resetDict() {
            dict.clear()
            codeSize = minCodeSize + 1
            maxCode = (1 shl codeSize) - 1
            nextCode = eoiCode + 1
        }

        val buffer = ByteArrayOutputStream()
        var curBits = 0
        var curBitsCount = 0

        fun writeBits(code: Int) {
            curBits = curBits or (code shl curBitsCount)
            curBitsCount += codeSize
            while (curBitsCount >= 8) {
                buffer.write(curBits and 0xFF)
                curBits = curBits shr 8
                curBitsCount -= 8
            }
        }

        out.write(minCodeSize)
        writeBits(clearCode)

        var prefix = -1
        for (b in indexedPixels) {
            val k = b.toInt() and 0xFF
            if (prefix == -1) {
                prefix = k
                continue
            }
            val key = (prefix shl 8) or k
            val code = dict[key]
            if (code != null) {
                prefix = code
            } else {
                writeBits(prefix)
                // A decoder adds its table entries one step behind the encoder, so the width grows only once
                // the entry about to be added no longer fits, not right after the last one that did
                if (nextCode > maxCode && codeSize < 12) {
                    codeSize++
                    maxCode = (1 shl codeSize) - 1
                }
                if (nextCode <= 4095) {
                    dict[key] = nextCode++
                } else {
                    writeBits(clearCode)
                    resetDict()
                }
                prefix = k
            }
        }
        if (prefix != -1) writeBits(prefix)
        writeBits(eoiCode)

        if (curBitsCount > 0) buffer.write(curBits and 0xFF)

        // Flush buffer in chunks of at most 254 bytes
        val bytes = buffer.toByteArray()
        var offset = 0
        while (offset < bytes.size) {
            val chunk = min(254, bytes.size - offset)
            out.write(chunk)
            out.write(bytes, offset, chunk)
            offset += chunk
        }
        out.write(0) // Block Terminator
    }

    private fun writeShort(out: OutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
    }
}

object GifExporter {
    private const val TAG = "GifExporter"
    private const val TARGET_WIDTH = 360

    /**
     * GIF delays are whole centiseconds, so a 125 ms frame can't be stored exactly. Rounding every frame to 120 ms
     * would make the GIF run 4% fast; alternating 12 and 13 keeps each frame on its true start time.
     */
    internal fun frameDelayMs(index: Int, intervalMs: Long): Int {
        val start = index * intervalMs / 10
        val end = (index + 1) * intervalMs / 10
        return ((end - start) * 10).toInt()
    }

    /** Every frame must be a real decode, not the nearest key frame, or the GIF would barely move. */
    private fun decodeFrame(retriever: MediaMetadataRetriever, timeUs: Long): Bitmap? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            // Scaled by the decoder: no full-resolution bitmap per frame (a 1440p frame alone is ~14 MB)
            retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, TARGET_WIDTH, TARGET_WIDTH * 4)
        } else {
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
        }

    suspend fun createGif(
        context: Context,
        source: Uri,
        startMs: Long,
        endMs: Long,
        onProgress: (Int) -> Unit,
    ): Uri? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        // Non-null until the file is finished, so a failure or cancellation never leaves a half-written GIF behind
        var output: OutputFile? = null
        try {
            retriever.setDataSource(context, source)
            val durationMs = (endMs - startMs).coerceIn(300L, 12_000L) // up to 12s
            val fps = 8
            val intervalMs = 1000L / fps
            val frameCount = (durationMs / intervalMs).toInt().coerceAtLeast(1)

            val created = OutputFile.create(context, MediaKind.GIF, suffix = "_anim")
            output = created
            var written = 0
            var gifWidth = 0
            var gifHeight = 0
            created.outputStream().buffered().use { stream ->
                val encoder = GifEncoder()
                for (i in 0 until frameCount) {
                    ensureActive()
                    val timeUs = (startMs + i * intervalMs) * 1000L
                    val frame = decodeFrame(retriever, timeUs)
                    if (frame != null) {
                        if (written == 0) {
                            gifWidth = TARGET_WIDTH
                            gifHeight = (frame.height.toFloat() / frame.width * TARGET_WIDTH).toInt().coerceAtLeast(1)
                        }
                        // Every frame must match the GIF's size, whatever size the decoder handed back
                        val scaled = frame.scale(gifWidth, gifHeight)
                        if (scaled !== frame) frame.recycle()
                        // Frames are encoded one at a time: holding all of them would take around 100 MB
                        if (written == 0) encoder.begin(gifWidth, gifHeight, stream)
                        encoder.addFrame(scaled, frameDelayMs(i, intervalMs), stream)
                        scaled.recycle()
                        written++
                    }
                    onProgress(i * 99 / frameCount)
                }
                if (written > 0) encoder.finish(stream)
            }
            onProgress(100)
            val uri = created.finish(keep = written > 0)
            output = null
            uri
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "GIF creation failed", e)
            null
        } catch (e: OutOfMemoryError) {
            // Before Android 8.1 each frame is decoded at full size; on a small heap that can run out. Say
            // "failed" instead of taking the whole app down.
            Log.e(TAG, "GIF creation ran out of memory", e)
            null
        } finally {
            output?.finish(keep = false)
            runCatching { retriever.release() }
        }
    }
}
