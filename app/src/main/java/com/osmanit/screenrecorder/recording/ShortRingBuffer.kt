package com.osmanit.screenrecorder.recording

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.min

/**
 * Thread-safe FIFO of PCM samples between an audio reader thread and the mixer. When full, the oldest samples
 * are dropped so latency stays bounded. [position] counts every sample that left the front (read, skipped or
 * dropped), which lets the mixer map buffered samples back to capture timestamps.
 */
class ShortRingBuffer(private val capacity: Int) {

    private val data = ShortArray(capacity)
    private val lock = ReentrantLock()
    private val dataAvailable = lock.newCondition()
    private var head = 0
    private var size = 0
    private var removed = 0L

    fun write(src: ShortArray, offset: Int, length: Int) = lock.withLock {
        var from = offset
        var count = length
        if (count > capacity) {
            removed += count - capacity
            from += count - capacity
            count = capacity
        }
        val overflow = size + count - capacity
        if (overflow > 0) {
            head = (head + overflow) % capacity
            size -= overflow
            removed += overflow
        }
        val tail = (head + size) % capacity
        val firstPart = min(count, capacity - tail)
        System.arraycopy(src, from, data, tail, firstPart)
        System.arraycopy(src, from + firstPart, data, 0, count - firstPart)
        size += count
        dataAvailable.signalAll()
    }

    fun read(dst: ShortArray, offset: Int, length: Int): Int = lock.withLock {
        val count = min(length, size)
        val firstPart = min(count, capacity - head)
        System.arraycopy(data, head, dst, offset, firstPart)
        System.arraycopy(data, 0, dst, offset + firstPart, count - firstPart)
        consume(count)
        count
    }

    fun skip(length: Int): Int = lock.withLock {
        val count = min(length, size)
        consume(count)
        count
    }

    fun available(): Int = lock.withLock { size }

    fun position(): Long = lock.withLock { removed }

    /** Waits until at least [count] samples are buffered; returns false on timeout. */
    fun awaitAvailable(count: Int, timeoutMs: Long): Boolean = lock.withLock {
        var remainingNanos = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (size < count) {
            if (remainingNanos <= 0) return false
            remainingNanos = dataAvailable.awaitNanos(remainingNanos)
        }
        true
    }

    private fun consume(count: Int) {
        head = (head + count) % capacity
        size -= count
        removed += count
    }
}
