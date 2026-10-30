package com.osmanit.screenrecorder.recording

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.util.Calendar
import java.util.TimeZone

class CaptureHelpersTest {

    @Test
    fun packRows_dropsRowPadding() {
        // 2x2 RGBA image whose rows are padded to 12 bytes (rowStride) instead of 8
        val plane = ByteBuffer.wrap(
            byteArrayOf(
                1, 2, 3, 4, 5, 6, 7, 8, 99, 99, 99, 99,
                9, 10, 11, 12, 13, 14, 15, 16,
            )
        )
        val packed = ImagePixels.packRows(plane, width = 2, height = 2, rowStride = 12, pixelStride = 4)
        val bytes = ByteArray(packed.remaining()).also { packed.get(it) }
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16), bytes)
    }

    @Test
    fun packRows_withoutPaddingIsACopy() {
        val source = ByteArray(16) { it.toByte() }
        val packed = ImagePixels.packRows(ByteBuffer.wrap(source), width = 2, height = 2, rowStride = 8, pixelStride = 4)
        assertEquals(0, packed.position())
        assertArrayEquals(source, ByteArray(16).also { packed.get(it) })
    }

    @Test
    fun drawingModel_undoAndClear() {
        val model = DrawingModel()
        assertFalse(model.undo())
        model.begin(1f, 2f, color = 7, widthPx = 5f)
        model.extend(3f, 4f)
        model.begin(10f, 10f, color = 8, widthPx = 5f)
        assertEquals(2, model.strokeList.size)
        assertEquals(listOf(1f, 2f, 3f, 4f), model.strokeList[0].points)
        assertTrue(model.undo())
        assertEquals(1, model.strokeList.size)
        model.clear()
        assertTrue(model.strokeList.isEmpty())
    }

    @Test
    fun drawingModel_extendWithoutStrokeIsIgnored() {
        val model = DrawingModel()
        model.extend(1f, 1f)
        assertTrue(model.strokeList.isEmpty())
    }

    @Test
    fun outputFileNames() {
        val date = Calendar.getInstance(TimeZone.getDefault()).apply { set(2026, Calendar.SEPTEMBER, 16, 21, 5, 9) }.time
        assertEquals("ScreenRecord_20260916_210509.mp4", OutputFile.fileName(MediaKind.VIDEO, date))
        assertEquals("ScreenRecord_20260916_210509_edit.mp4", OutputFile.fileName(MediaKind.VIDEO, date, "_edit"))
        assertEquals("Screenshot_20260916_210509.png", OutputFile.fileName(MediaKind.SCREENSHOT, date))
        assertEquals("Movies/ScreenRecorder", MediaKind.VIDEO.relativeDir)
        assertEquals("Pictures/ScreenRecorder", MediaKind.SCREENSHOT.relativeDir)
    }
}
