package com.osmanit.screenrecorder.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamBitrateControllerTest {

    private val second = 1_000_000_000L
    private val ms = 1_000_000L
    private val ceiling = 8_000_000

    @Test
    fun stepsDownToJustUnderWhatTheConnectionCarries() {
        val controller = StreamBitrateController(ceiling, startNs = 0)

        assertEquals(3_200_000, controller.update(1_500 * ms, 4_000_000, 3 * second))
        assertEquals(3_200_000, controller.softCeiling)
    }

    @Test
    fun withoutAMeasurementStepsDownByAQuarter() {
        val controller = StreamBitrateController(ceiling, startNs = 0)

        assertEquals(6_000_000, controller.update(1_500 * ms, 0, 3 * second))
    }

    @Test
    fun aKeyFrameGoingOutWithinMomentsIsNotCongestion() {
        val controller = StreamBitrateController(ceiling, startNs = 0)

        assertNull(controller.update(300 * ms, 4_000_000, 3 * second))
        assertNull(controller.update(900 * ms, 4_000_000, 4 * second))
        assertEquals(ceiling, controller.current)
    }

    @Test
    fun waitsForTheOldBacklogToDrainInsteadOfSteppingAgain() {
        val controller = StreamBitrateController(ceiling, startNs = 0)
        controller.update(1_500 * ms, 4_000_000, 3 * second) // 3.2 Mbps fits a 4 Mbps uplink

        // Frames queued at 8 Mbps still go out first, so the wait keeps growing for a while
        assertNull(controller.update(2_500 * ms, 4_000_000, 6 * second))
        assertEquals(3_200_000, controller.current)
        // ...but not without end
        assertEquals(2_880_000, controller.update(5_000 * ms, 4_000_000, 8 * second))
    }

    @Test
    fun stepsAgainWhenTheConnectionMeasuresSlower() {
        val controller = StreamBitrateController(ceiling, startNs = 0)
        controller.update(1_500 * ms, 4_000_000, 3 * second)

        assertEquals(1_600_000, controller.update(2_000 * ms, 2_000_000, 6 * second))
    }

    @Test
    fun withoutMeasurementsGivesTheQueueTimeBetweenSteps() {
        val controller = StreamBitrateController(ceiling, startNs = 0)
        controller.update(1_500 * ms, 0, 3 * second)

        assertNull(controller.update(1_500 * ms, 0, 4 * second))
        assertEquals(4_500_000, controller.update(1_500 * ms, 0, 5 * second))
    }

    @Test
    fun neverGoesBelowTheFloor() {
        val controller = StreamBitrateController(ceiling, floor = 1_000_000, startNs = 0)
        var now = 0L
        repeat(20) {
            now += 3 * second
            controller.update(5 * second, 0, now)
        }

        assertEquals(1_000_000, controller.current)
        assertNull(controller.update(5 * second, 0, now + 3 * second))
    }

    @Test
    fun staysAtTheRateItSteppedDownToThenEdgesUpAfterALongCalm() {
        val controller = StreamBitrateController(ceiling, startNs = 0)
        controller.update(1_500 * ms, 4_000_000, 3 * second)

        var now = 4 * second
        repeat(6) {
            assertNull(controller.update(0, 3_200_000, now))
            now += 9 * second
        }
        assertEquals(3_200_000, controller.current)

        assertEquals(3_520_000, controller.update(0, 3_200_000, 64 * second))
        assertEquals(3_520_000, controller.softCeiling)
    }

    @Test
    fun startsLowAndClimbsQuicklyUntilTheFirstCongestion() {
        val controller = StreamBitrateController(ceiling, initial = 2_500_000, startNs = 0)

        assertNull(controller.update(0, 2_500_000, 1 * second)) // prompt from here
        assertEquals(3_000_000, controller.update(0, 2_500_000, 4 * second))
        assertNull(controller.update(0, 3_000_000, 5 * second))
        assertEquals(3_600_000, controller.update(0, 3_000_000, 7 * second))
    }

    @Test
    fun aSlowSpellResetsTheClearClock() {
        val controller = StreamBitrateController(ceiling, initial = 2_500_000, startNs = 0)

        controller.update(0, 2_500_000, 1 * second)
        controller.update(400 * ms, 2_500_000, 3 * second) // neither prompt nor congested
        controller.update(0, 2_500_000, 4 * second)
        assertNull(controller.update(0, 2_500_000, 6 * second))
        assertEquals(3_000_000, controller.update(0, 2_500_000, 7 * second))
    }

    @Test
    fun aHotPhoneCapsTheBitrateWhateverTheNetworkAllows() {
        val controller = StreamBitrateController(ceiling, startNs = 0)

        assertEquals(4_000_000, controller.setCap(4_000_000, 1 * second))
        assertNull(controller.update(0, ceiling, 20 * second)) // clear network, still capped
        assertEquals(4_000_000, controller.current)
    }

    @Test
    fun climbsBackOnceThePhoneCools() {
        val controller = StreamBitrateController(ceiling, startNs = 0)
        controller.setCap(4_000_000, 1 * second)
        controller.update(0, ceiling, 2 * second)

        assertNull(controller.setCap(ceiling, 3 * second)) // lifting the cap changes nothing by itself
        assertEquals(4_800_000, controller.update(0, ceiling, 5 * second))
    }

    @Test
    fun stopsAtTheCeiling() {
        val controller = StreamBitrateController(ceiling, startNs = 0)

        assertNull(controller.update(0, ceiling, 60 * second))
        assertEquals(ceiling, controller.current)
    }
}
