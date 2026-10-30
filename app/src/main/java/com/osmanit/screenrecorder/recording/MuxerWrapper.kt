package com.osmanit.screenrecorder.recording

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import java.nio.ByteBuffer

/**
 * Thread-safe front for [MediaMuxer]. Samples that arrive before every expected track has been added are copied
 * and replayed once the muxer starts, so the opening video key frame is never lost. Timestamps are kept strictly
 * increasing per track, which MPEG4Writer requires.
 */
class MuxerWrapper(private val muxer: MediaMuxer, private val expectedTracks: Int) {

    private class PendingSample(val track: Int, val data: ByteBuffer, val ptsUs: Long, val flags: Int)

    private val lock = Any()
    private val pending = ArrayDeque<PendingSample>()
    private val lastPtsUs = LongArray(MAX_TRACKS) { Long.MIN_VALUE }
    private val info = MediaCodec.BufferInfo()
    private var pendingBytes = 0
    private var tracksAdded = 0
    private var started = false
    private var finished = false
    private var samplesWritten = 0L

    fun addTrack(format: MediaFormat): Int {
        synchronized(lock) {
            val track = muxer.addTrack(format)
            tracksAdded++
            if (tracksAdded == expectedTracks) {
                muxer.start()
                started = true
                while (pending.isNotEmpty()) {
                    val sample = pending.removeFirst()
                    write(sample.track, sample.data, sample.ptsUs, sample.flags)
                }
                pendingBytes = 0
            }
            return track
        }
    }

    /** [buffer] must be positioned at the start of the sample with its limit at the end. */
    fun writeSample(track: Int, buffer: ByteBuffer, ptsUs: Long, flags: Int) {
        synchronized(lock) {
            if (finished) return
            if (started) {
                write(track, buffer, ptsUs, flags)
                return
            }
            val size = buffer.remaining()
            if (pendingBytes + size > MAX_PENDING_BYTES) {
                Log.w(TAG, "Dropping a sample while waiting for all tracks")
                return
            }
            val copy = ByteBuffer.allocate(size)
            copy.put(buffer)
            copy.flip()
            pending.addLast(PendingSample(track, copy, ptsUs, flags))
            pendingBytes += size
        }
    }

    /** Finalizes the file; returns true if it holds playable media. Safe to call more than once. */
    fun finish(): Boolean {
        synchronized(lock) {
            if (finished) return false
            finished = true
            var playable = false
            if (started && samplesWritten > 0) {
                playable = try {
                    muxer.stop()
                    true
                } catch (e: Exception) {
                    Log.e(TAG, "Muxer stop failed", e)
                    false
                }
            }
            try {
                muxer.release()
            } catch (e: Exception) {
                Log.e(TAG, "Muxer release failed", e)
            }
            pending.clear()
            return playable
        }
    }

    private fun write(track: Int, buffer: ByteBuffer, ptsUs: Long, flags: Int) {
        val pts = if (ptsUs <= lastPtsUs[track]) lastPtsUs[track] + 1 else ptsUs
        lastPtsUs[track] = pts
        info.set(buffer.position(), buffer.remaining(), pts, flags)
        muxer.writeSampleData(track, buffer, info)
        samplesWritten++
    }

    private companion object {
        const val TAG = "MuxerWrapper"
        const val MAX_TRACKS = 2
        const val MAX_PENDING_BYTES = 32 * 1024 * 1024
    }
}
