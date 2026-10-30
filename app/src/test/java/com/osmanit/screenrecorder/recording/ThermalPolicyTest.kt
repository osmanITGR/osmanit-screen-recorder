package com.osmanit.screenrecorder.recording

import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThermalPolicyTest {

    @Test
    fun aCoolOrLightlyWarmPhoneKeepsEverything() {
        assertEquals(1f, ThermalPolicy.liveBitrateScale(PowerManager.THERMAL_STATUS_NONE))
        assertEquals(1f, ThermalPolicy.liveBitrateScale(PowerManager.THERMAL_STATUS_LIGHT))
        assertFalse(ThermalPolicy.slowFacecam(PowerManager.THERMAL_STATUS_LIGHT))
    }

    @Test
    fun shedsMoreTheHotterItGets() {
        assertEquals(0.75f, ThermalPolicy.liveBitrateScale(PowerManager.THERMAL_STATUS_MODERATE))
        assertEquals(0.5f, ThermalPolicy.liveBitrateScale(PowerManager.THERMAL_STATUS_SEVERE))
        assertEquals(0.4f, ThermalPolicy.liveBitrateScale(PowerManager.THERMAL_STATUS_CRITICAL))
        assertEquals(0.4f, ThermalPolicy.liveBitrateScale(PowerManager.THERMAL_STATUS_SHUTDOWN))
        assertTrue(ThermalPolicy.slowFacecam(PowerManager.THERMAL_STATUS_MODERATE))
    }
}
