package com.osmanit.screenrecorder.ui

import android.content.Context
import androidx.compose.runtime.Composable

/** Play edition: free, so there is nothing to pay for and no gate. The premium edition has the real one. */
@Composable
fun AccessGate(content: @Composable () -> Unit) = content()

object AppAccess {
    @Suppress("UNUSED_PARAMETER")
    fun isOpen(context: Context): Boolean = true
}
