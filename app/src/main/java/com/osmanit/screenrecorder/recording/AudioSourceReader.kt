package com.osmanit.screenrecorder.recording

import android.media.AudioRecord
import android.media.AudioTimestamp
import android.os.Build
import android.os.Process
import android.util.Log

/**
 * Pumps one [AudioRecord] into a ring buffer on its own thread, so a source that delivers in bursts (playback
 * capture often does) never makes the other source overflow while the mixer waits on it.
 *
 * The record can be exchanged mid-recording through [swapTo] without the mixer noticing: the ring buffer and
 * the thread stay the same, only the underlying input changes. That is how a capture the platform has silenced
 * (every app's microphone during a call) is moved onto a source that is allowed to keep running.
 */
class AudioSourceReader(
    initialRecord: AudioRecord,
    val channels: Int,
    val sampleRate: Int,
    name: String,
) {
    // Room to ride out the mixer stalling for a few seconds (the phone busy starting another app) without losing sound
    val buffer = ShortRingBuffer(sampleRate * channels * BUFFER_SECONDS)

    // Only the read thread swaps these out, so it alone ever owns a record and nothing can read a released one
    @Volatile
    private var record: AudioRecord = initialRecord

    @Volatile
    private var pendingRecord: AudioRecord? = null

    /** Held while a record is started, stopped or released, so a swap and a [release] can't both own one. */
    private val recordLock = Any()

    val audioSessionId: Int get() = record.audioSessionId

    @Volatile
    private var running = false

    /** True once the platform's audio service has dropped this source; it delivers nothing from then on. */
    @Volatile
    var died = false
        private set
    private val thread = Thread(::readLoop, name)
    private val timestamp = AudioTimestamp()

    fun start() {
        record.startRecording()
        running = true
        thread.start()
    }

    /**
     * Hands [replacement] (already configured, not yet started) to the read thread, which starts it and retires
     * the current record between two reads - within one chunk, about 20 ms. Returns false if there is no running
     * thread to apply it, in which case the caller still owns [replacement].
     */
    fun swapTo(replacement: AudioRecord): Boolean = synchronized(recordLock) {
        // Checked and handed over under the lock: a release() slipping in between would otherwise never see the
        // replacement, and nothing would ever free it
        if (!running) return false
        pendingRecord = replacement
        true
    }

    /**
     * Capture time, in microseconds on the System.nanoTime clock, of the frame at [framePosition] counted from the
     * start of recording. Returns null when the platform can't report a timestamp for this source.
     */
    fun captureTimeUs(framePosition: Long): Long? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return null
        val current = record
        if (current.getTimestamp(timestamp, AudioTimestamp.TIMEBASE_MONOTONIC) != AudioRecord.SUCCESS) return null
        val offsetNs = (framePosition - timestamp.framePosition) * 1_000_000_000L / sampleRate
        return (timestamp.nanoTime + offsetNs) / 1000
    }

    /** Stops the thread and releases the record. */
    fun release() {
        running = false
        // Stop before the join so a blocking read returns at once; the lock keeps it clear of a swap in flight
        synchronized(recordLock) {
            try {
                record.stop()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Record was not recording", e)
            }
        }
        if (thread.isAlive) thread.join(500)
        synchronized(recordLock) {
            record.release()
            // A swap requested just before the stop never reached the read thread; nobody else can free it
            pendingRecord?.release()
            pendingRecord = null
        }
    }

    private fun readLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val chunk = ShortArray(sampleRate / 50 * channels) // 20 ms
        while (running) {
            pendingRecord?.let { next ->
                pendingRecord = null
                applySwap(next)
            }
            val read = record.read(chunk, 0, chunk.size)
            when {
                read > 0 -> buffer.write(chunk, 0, read)
                read == AudioRecord.ERROR_DEAD_OBJECT -> {
                    Log.e(TAG, "Audio source died")
                    died = true
                    return
                }
                read < 0 -> Thread.sleep(10)
            }
        }
    }

    /** Read thread only. Keeps the old record if the new one won't start, so the reader never falls silent. */
    private fun applySwap(next: AudioRecord) {
        synchronized(recordLock) {
            // release() may have run while this was queued; it owns the teardown from that point on
            if (!running) {
                next.release()
                return
            }
            try {
                next.startRecording()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Replacement source would not start", e)
                next.release()
                return
            }
            val previous = record
            record = next
            try {
                previous.stop()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Previous record was not recording", e)
            }
            previous.release()
        }
        Log.i(TAG, "Swapped to a replacement audio source")
    }

    companion object {
        private const val TAG = "AudioSourceReader"
        const val BUFFER_SECONDS = 4
    }
}
