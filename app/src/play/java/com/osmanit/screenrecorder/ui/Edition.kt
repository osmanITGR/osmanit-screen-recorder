package com.osmanit.screenrecorder.ui

import androidx.compose.runtime.Composable

/**
 * Play Store edition. Call recording is left out: it depends on a privileged permission, hidden APIs through
 * Shizuku and an always-on microphone service, none of which Google Play policy allows. Self-updating is left
 * out for the same reason - Play's Device and Network Abuse policy reserves updates to Play itself, so this
 * edition carries no updater, no install permission and no download URL at all.
 *
 * It is also free and unlimited, with nothing to unlock: a paid unlock inside a Play app would have to go
 * through Google Play's billing.
 */
object Edition {
    val callsScreen: (@Composable () -> Unit)? = null
    val updateSection: (@Composable () -> Unit)? = null
    val licenceSection: (@Composable () -> Unit)? = null

    /** Says on the home screen that this version records no call audio. */
    val homeNotice: (@Composable () -> Unit)? = { CallAudioNotice() }

    /** Nothing to sell here: a paid unlock in a Play app would have to go through Play's billing. */
    val homeOffer: (@Composable () -> Unit)? = null
}
