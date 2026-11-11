package com.osmanit.screenrecorder.ads

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Premium edition: no ads, and no ads SDK either. Being rid of them is half of what this edition is paid
 * for, so the dependency is left out of the build entirely - which also keeps the advertising identifier
 * and the AD_ID permission out of it.
 *
 * Every call here does nothing, so the shared screens can ask for a banner without caring which edition
 * they are running in.
 */
object Ads {
    const val enabled = false

    fun start(activity: Activity) = Unit

    @Composable
    fun Banner(modifier: Modifier = Modifier) = Unit
}
