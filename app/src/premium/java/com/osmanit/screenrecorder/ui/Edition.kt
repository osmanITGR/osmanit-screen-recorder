package com.osmanit.screenrecorder.ui

import androidx.compose.runtime.Composable

/** Premium edition: everything, including phone-call recording (Magisk priv-app or Shizuku). */
object Edition {
    val callsScreen: (@Composable () -> Unit)? = { CallsScreen() }

    /**
     * This edition is handed out from the developer's own site, so it updates itself. The Play edition leaves
     * this null: an app on Google Play may not update itself by any route other than Play's own.
     */
    val updateSection: (@Composable () -> Unit)? = { UpdateSection() }

    /** Where call audio is unlocked. The Play edition is free and unlimited, so it has nothing to unlock. */
    val licenceSection: (@Composable () -> Unit)? = { LicenceSection() }

    /** The Play edition explains here that it records no call audio; this edition does, so it has nothing to say. */
    val homeNotice: (@Composable () -> Unit)? = null

    /** Buying or renewing call audio, in a card just above the tips. */
    val homeOffer: (@Composable () -> Unit)? = { LicenceHomeCard() }
}
