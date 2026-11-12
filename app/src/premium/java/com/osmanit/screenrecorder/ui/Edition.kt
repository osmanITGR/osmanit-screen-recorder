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

    /** Here: buying call audio, impossible to miss while it is locked or running out. */
    val homeNotice: (@Composable () -> Unit)? = { LicenceHomeCard() }
}
