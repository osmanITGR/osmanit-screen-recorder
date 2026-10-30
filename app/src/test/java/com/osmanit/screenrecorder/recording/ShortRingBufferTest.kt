package com.osmanit.screenrecorder.recording

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.concurrent.thread

class ShortRingBufferTest {

    @Test
    fun readsInOrderAcrossWrapAround() {
        val buffer = ShortRingBuffer(5)
        buffer.write(shortArrayOf(1, 2, 3, 4), 0, 4)
        val first = ShortArray(3)
        assertEquals(3, buffer.read(first, 0, 3))
        assertArrayEquals(shortArrayOf(1, 2, 3), first)

        buffer.write(shortArrayOf(5, 6, 7), 0, 3) // wraps
        val rest = ShortArray(10)
        assertEquals(4, buffer.read(rest, 0, 10))
        assertArrayEquals(shortArrayOf(4, 5, 6, 7), rest.copyOf(4))
        assertEquals(7L, buffer.position())
    }

    @Test
    fun overflowDropsOldestAndAdvancesPosition() {
        val buffer = ShortRingBuffer(4)
        buffer.write(shortArrayOf(1, 2, 3), 0, 3)
        buffer.write(shortArrayOf(4, 5, 6), 0, 3)
        assertEquals(4, buffer.available())
        assertEquals(2L, buffer.position())
        val out = ShortArray(4)
        buffer.read(out, 0, 4)
        assertArrayEquals(shortArrayOf(3, 4, 5, 6), out)
        assertEquals(6L, buffer.position())
    }

    @Test
    fun writeLargerThanCapacityKeepsNewest() {
        val buffer = ShortRingBuffer(3)
        buffer.write(shortArrayOf(1, 2, 3, 4, 5), 0, 5)
        val out = ShortArray(3)
        buffer.read(out, 0, 3)
        assertArrayEquals(shortArrayOf(3, 4, 5), out)
        assertEquals(5L, buffer.position())
    }

    @Test
    fun skipCountsTowardsPosition() {
        val buffer = ShortRingBuffer(8)
        buffer.write(shortArrayOf(1, 2, 3, 4), 0, 4)
        assertEquals(3, buffer.skip(3))
        assertEquals(1, buffer.available())
        assertEquals(3L, buffer.position())
    }

    @Test
    fun awaitAvailableTimesOutAndWakesOnWrite() {
        val buffer = ShortRingBuffer(8)
        assertFalse(buffer.awaitAvailable(2, timeoutMs = 20))
        val writer = thread {
            Thread.sleep(30)
            buffer.write(shortArrayOf(1, 2), 0, 2)
        }
        assertTrue(buffer.awaitAvailable(2, timeoutMs = 2000))
        writer.join()
    }
}
