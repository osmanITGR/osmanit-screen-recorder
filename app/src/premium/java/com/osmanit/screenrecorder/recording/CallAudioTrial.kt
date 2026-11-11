package com.osmanit.screenrecorder.recording

import android.content.Context
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.licence.Licence

/**
 * Premium edition: ordinary screen recording is unlimited, exactly as in the Play edition. Only the one thing
 * this edition is sold for - keeping the sound during a call - is time-limited until the user unlocks it.
 * The video is never cut short; after the trial minutes the call audio simply stops.
 */
object CallAudioTrial {
    const val applies = true

    /** Minutes of call audio a locked copy records, per recording. */
    const val TRIAL_MINUTES = 2L

    /** True when this copy must stop the call audio after [TRIAL_MINUTES]. */
    fun limitReached(context: Context): Boolean = Licence.isEnforced(context) && !Licence.isUnlocked(context)

    /** What to tell the user when the trial minutes run out. The wording lives in this edition's resources. */
    fun endedMessage(context: Context): String? = context.getString(R.string.toast_call_audio_trial_ended, TRIAL_MINUTES)
}
