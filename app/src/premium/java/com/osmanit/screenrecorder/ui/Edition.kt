package com.osmanit.screenrecorder.ui

import androidx.compose.runtime.Composable

/** Premium edition: everything, including phone-call recording (Magisk priv-app or Shizuku). */
object Edition {
    val callsScreen: (@Composable () -> Unit)? = { CallsScreen() }
}
