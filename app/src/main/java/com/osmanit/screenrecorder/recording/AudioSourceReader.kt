package com.osmanit.screenrecorder.recording

import android.media.AudioRecord
import android.media.AudioTimestamp
import android.os.Build
import android.os.Process
import android.util.Log

/**
 * Pumps one [AudioRecord] into a ring buffer on its own thread, so a source that delivers in bursts (playback
 * capture often does) never makes the other source overflow while the mixer waits on it.
 */
class AudioSourceReader(
    private val record: AudioRecord,
    val channels: Int,
    val sampleRate: Int,
    name: String,
) {
    val buffer = ShortRingBuffer(sampleRate * channels)
    val audioSessionId: Int get() = record.audioSessionId

    @Volatile
    private var running = false
    private val thread = Thread(::readLoop, name)
    private val timestamp = AudioTimestamp()

    fun start() {
        record.startRecording()
        running = true
        thread.start()
    }

    /**
     * Capture time, in microseconds on the System.nanoTime clock, of the frame at [framePosition] counted from the
     * start of recording. Returns null when the platform can't report a timestamp for this source.
     */
    fun captureTimeUs(framePosition: Long): Long? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return null
        if (record.getTimestamp(timestamp, AudioTimestamp.TIMEBASE_MONOTONIC) != AudioRecord.SUCCESS) return null
        val offsetNs = (framePosition - timestamp.framePosition) * 1_000_000_000L / sampleRate
        return (timestamp.nanoTime + offsetNs) / 1000
    }

    /** Stops the thread and releases the record. */
    fun release() {
        running = false
        try {
            record.stop()
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Record was not recording", e)
        }
        if (thread.isAlive) thread.join(500)
        record.release()
    }

    private fun readLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val chunk = ShortArray(sampleRate / 50 * channels) // 20 ms
        while (running) {
            val read = record.read(chunk, 0, chunk.size)
            when {
                read > 0 -> buffer.write(chunk, 0, read)
                read == AudioRecord.ERROR_DEAD_OBJECT -> {
                    Log.e(TAG, "Audio source died")
                    return
                }
                read < 0 -> Thread.sleep(10)
            }
        }
    }

    private companion object {
        const val TAG = "AudioSourceReader"
    }
}
