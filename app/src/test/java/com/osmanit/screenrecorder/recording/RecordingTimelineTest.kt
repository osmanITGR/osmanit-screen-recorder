package com.osmanit.screenrecorder.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingTimelineTest {

    @Test
    fun withoutPausesTimestampsPassThrough() {
        val timeline = RecordingTimeline()
        assertEquals(5_000L, timeline.map(5_000))
    }

    @Test
    fun samplesInsidePauseAreDropped() {
        val timeline = RecordingTimeline()
        timeline.pause(1_000)
        assertTrue(timeline.isPaused())
        assertEquals(RecordingTimeline.DROPPED, timeline.map(1_500))
        assertEquals(900L, timeline.map(900))
    }

    @Test
    fun afterResumeTimestampsShiftBackByPausedTime() {
        val timeline = RecordingTimeline()
        timeline.pause(1_000)
        timeline.resume(4_000)
        assertFalse(timeline.isPaused())
        assertEquals(1_000L, timeline.map(4_000))
        assertEquals(2_000L, timeline.map(5_000))
    }

    @Test
    fun lateFrameFromBeforePauseKeepsItsOriginalPosition() {
        val timeline = RecordingTimeline()
        timeline.pause(1_000)
        timeline.resume(4_000)
        // A frame captured before the pause but delivered after resume must not jump backwards past later frames
        assertEquals(999L, timeline.map(999))
    }

    @Test
    fun multiplePausesAccumulate() {
        val timeline = RecordingTimeline()
        timeline.pause(1_000)
        timeline.resume(2_000)
        timeline.pause(3_000)
        timeline.resume(6_000)
        assertEquals(1_500L, timeline.map(2_500))
        assertEquals(RecordingTimeline.DROPPED, timeline.map(4_000))
        assertEquals(3_000L, timeline.map(7_000))
    }

    @Test
    fun repeatedPauseOrResumeIsIgnored() {
        val timeline = RecordingTimeline()
        timeline.resume(500)
        timeline.pause(1_000)
        timeline.pause(1_500)
        timeline.resume(2_000)
        timeline.resume(9_000)
        assertEquals(2_000L, timeline.map(3_000))
    }
}
