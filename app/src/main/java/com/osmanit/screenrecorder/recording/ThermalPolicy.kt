package com.osmanit.screenrecorder.recording

import android.os.PowerManager

/**
 * How much to shed as the phone heats up, by the thermal status Android reports (Android 10+). A throttled phone
 * slows everything, and the game being recorded or streamed is what the player notices first, so load comes off
 * before the system has to clamp the CPU.
 */
object ThermalPolicy {

    /** Share of the usual live bitrate allowed: less to encode, encrypt and transmit is less heat. */
    fun liveBitrateScale(status: Int): Float = when {
        status >= PowerManager.THERMAL_STATUS_CRITICAL -> 0.4f
        status >= PowerManager.THERMAL_STATUS_SEVERE -> 0.5f
        status >= PowerManager.THERMAL_STATUS_MODERATE -> 0.75f
        else -> 1f
    }

    /** The camera is among the heaviest things running beside a game; it slows down once the phone is warm. */
    fun slowFacecam(status: Int): Boolean = status >= PowerManager.THERMAL_STATUS_MODERATE
}
