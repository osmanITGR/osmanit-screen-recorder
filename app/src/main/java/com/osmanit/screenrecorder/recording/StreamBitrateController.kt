package com.osmanit.screenrecorder.recording

import kotlin.math.max
import kotlin.math.min

/**
 * Picks the video bitrate while live streaming, from how long frames wait before they go out over the network and
 * how fast they actually go out.
 *
 * Dropping frames when sending can't keep up leaves the stream stuttering and, since the same encoder also feeds
 * the saved file, gains nothing for the recording either. Waiting time rather than queued bytes says when the
 * connection is falling behind, so that a single large key frame, which goes out within moments, never counts. Once
 * it is behind, what went out over the last moments is what the connection carries, so one step lands just under
 * that instead of guessing downwards step after step.
 *
 * A stream that keeps climbing back to the rate that choked the uplink fills it again and again, and while it is
 * full every other app's traffic on the phone stalls with it. So after congestion the climb stops at the rate it
 * stepped down to, and that limit only edges up again after a long calm spell, in case the connection has improved.
 * Until the first congestion there is nothing to be careful of, so a low start climbs quickly.
 */
class StreamBitrateController(
    private val ceiling: Int,
    private val floor: Int = MIN_BITRATE,
    initial: Int = ceiling,
    startNs: Long,
) {
    var current: Int = initial.coerceIn(floor, ceiling)
        private set

    /** Highest bitrate climbing may reach for now. */
    var softCeiling: Int = ceiling
        private set

    // A limit from outside the network (the phone running hot), never above [ceiling]
    private var cap = ceiling

    private var lastChangeNs = startNs
    private var clearSinceNs = -1L
    private var softCeilingSetNs = startNs
    private var everCongested = false
    // The wait when this congested spell last stepped down, or -1 outside a spell
    private var delayAtStepNs = -1L

    /**
     * [uplinkBps] is how many video bits per second went out over the last moments, or 0 when not known yet. Returns
     * a new bitrate when it should change, or null to keep the current one.
     */
    fun update(sendDelayNs: Long, uplinkBps: Int, nowNs: Long): Int? {
        when {
            sendDelayNs > CONGESTED_DELAY_NS -> {
                clearSinceNs = -1
                everCongested = true
                val fits = uplinkBps * 4L / 5
                if (delayAtStepNs >= 0) {
                    // Already stepped down: frames queued at the old rate still have to go out first, and the wait
                    // goes on growing for a while even though the new rate fits. Step again only when the connection
                    // measures slower still, or the wait keeps climbing well past the last step.
                    val stillFits = uplinkBps > 0 && current <= fits
                    if (stillFits && sendDelayNs < delayAtStepNs + RUNAWAY_GROWTH_NS) return null
                }
                if (nowNs - lastChangeNs < STEP_DOWN_INTERVAL_NS || current <= floor) return null
                val target = if (uplinkBps > 0) min(current.toLong() * 9 / 10, fits) else current.toLong() * 3 / 4
                val next = max(floor.toLong(), target).toInt()
                delayAtStepNs = sendDelayNs
                softCeiling = next
                softCeilingSetNs = nowNs
                return change(next, nowNs)
            }
            sendDelayNs < CLEAR_DELAY_NS -> {
                delayAtStepNs = -1
                if (clearSinceNs < 0) clearSinceNs = nowNs
                if (softCeiling < ceiling && nowNs - softCeilingSetNs >= SOFT_CEILING_RELAX_NS) {
                    softCeiling = min(ceiling, softCeiling + softCeiling / 10)
                    softCeilingSetNs = nowNs
                }
                val limit = min(softCeiling, cap)
                if (current >= limit) return null
                val wait = if (everCongested) STEP_UP_AFTER_NS else FIRST_CLIMB_STEP_NS
                if (nowNs - clearSinceNs < wait || nowNs - lastChangeNs < wait) return null
                val step = if (everCongested) current / 10 else current / 5
                return change(min(limit, current + max(step, MIN_STEP_UP)), nowNs)
            }
            else -> {
                clearSinceNs = -1
                return null
            }
        }
    }

    /** Limits the bitrate to [value] whatever the network allows; returns the new bitrate if it had to come down. */
    fun setCap(value: Int, nowNs: Long): Int? {
        cap = value.coerceIn(floor, ceiling)
        return if (current > cap) change(cap, nowNs) else null
    }

    private fun change(bitrate: Int, nowNs: Long): Int? {
        if (bitrate == current) return null
        current = bitrate
        lastChangeNs = nowNs
        return bitrate
    }

    companion object {
        const val MIN_BITRATE = 1_000_000
        private const val MIN_STEP_UP = 250_000
        private const val CONGESTED_DELAY_NS = 1_000_000_000L
        private const val CLEAR_DELAY_NS = 150_000_000L
        private const val STEP_DOWN_INTERVAL_NS = 2_000_000_000L
        private const val RUNAWAY_GROWTH_NS = 3_000_000_000L
        private const val STEP_UP_AFTER_NS = 8_000_000_000L
        private const val FIRST_CLIMB_STEP_NS = 3_000_000_000L
        private const val SOFT_CEILING_RELAX_NS = 60_000_000_000L
    }
}
