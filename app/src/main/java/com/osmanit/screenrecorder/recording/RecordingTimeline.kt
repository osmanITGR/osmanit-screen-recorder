package com.osmanit.screenrecorder.recording

/**
 * Maps capture timestamps (microseconds on the System.nanoTime clock) onto the output file's timeline by
 * cutting out paused spans. Frames captured inside a pause are dropped; frames after it shift back by the
 * total paused time before them, so late-arriving frames from before a resume still land in order.
 */
class RecordingTimeline {

    private val spans = ArrayList<LongArray>()

    @Synchronized
    fun pause(nowUs: Long) {
        if (!isPaused()) spans.add(longArrayOf(nowUs, OPEN))
    }

    @Synchronized
    fun resume(nowUs: Long) {
        val last = spans.lastOrNull() ?: return
        if (last[1] == OPEN) last[1] = maxOf(nowUs, last[0])
    }

    @Synchronized
    fun isPaused(): Boolean = spans.lastOrNull()?.get(1) == OPEN

    /** Returns the output timestamp, or [DROPPED] if the sample was captured while paused. */
    @Synchronized
    fun map(captureUs: Long): Long {
        var pausedBefore = 0L
        for (span in spans) {
            if (captureUs < span[0]) break
            if (captureUs < span[1]) return DROPPED
            pausedBefore += span[1] - span[0]
        }
        return captureUs - pausedBefore
    }

    companion object {
        const val DROPPED = -1L
        private const val OPEN = Long.MAX_VALUE
    }
}
