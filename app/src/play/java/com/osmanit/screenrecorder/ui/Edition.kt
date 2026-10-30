package com.osmanit.screenrecorder.ui

import androidx.compose.runtime.Composable

/**
 * Play Store edition. Call recording is left out: it depends on a privileged permission, hidden APIs through
 * Shizuku and an always-on microphone service, none of which Google Play policy allows.
 */
object Edition {
    val callsScreen: (@Composable () -> Unit)? = null
}
