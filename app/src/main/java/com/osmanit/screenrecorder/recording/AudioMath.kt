package com.osmanit.screenrecorder.recording

import kotlin.math.pow
import kotlin.math.roundToInt

object AudioMath {

    /**
     * Mixes a mono mic signal with an internal signal that is already interleaved at [outChannels], writing
     * [frames] interleaved frames to [out]. Each source is scaled by its gain and the sum is clipped to 16 bits.
     * A null source, or one shorter than [frames], contributes silence for the missing part.
     */
    fun mix(
        mic: ShortArray?, micFrames: Int, micGain: Float,
        internal: ShortArray?, internalFrames: Int, internalGain: Float,
        out: ShortArray, frames: Int, outChannels: Int,
    ) {
        for (f in 0 until frames) {
            val micSample = if (mic != null && f < micFrames) mic[f] * micGain else 0f
            val hasInternal = internal != null && f < internalFrames
            for (c in 0 until outChannels) {
                val i = f * outChannels + c
                val internalSample = if (hasInternal) internal[i] * internalGain else 0f
                out[i] = clip(micSample + internalSample)
            }
        }
    }

    fun clip(value: Float): Short = value.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

    fun gainFromPercent(percent: Int): Float = percent.coerceAtLeast(0) / 100f

    fun gainFromPercentAndBoost(percent: Int, boostDb: Int): Float {
        val base = gainFromPercent(percent)
        val boost = if (boostDb <= 0) 1f else 10.0.pow(boostDb / 20.0).toFloat()
        return base * boost
    }
}
