package com.osmanit.screenrecorder.recording

import android.content.Context

/**
 * Play edition: free and unlimited, with no trial and nothing to unlock. It cannot record call audio at all
 * (see [CaptureAssist]), so there is no limit here to apply - and a paid unlock inside a Play app would have
 * to go through Google Play's billing, which is a road this edition deliberately does not take.
 *
 * Because of that, none of the trial or unlock wording exists in this edition's resources either.
 */
object CallAudioTrial {
    const val applies = false

    /** Unused here; declared so the shared recording code can read it in either edition. */
    const val TRIAL_MINUTES = 0L

    fun limitReached(context: Context): Boolean = false

    /** Never happens here, so there is nothing to say. */
    fun endedMessage(context: Context): String? = null
}
