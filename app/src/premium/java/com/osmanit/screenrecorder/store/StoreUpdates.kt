package com.osmanit.screenrecorder.store

import androidx.activity.ComponentActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Premium edition: not installed from Google Play, so Play's update flow has nothing to offer it. This
 * edition updates itself from the website instead (see PremiumUpdater). Everything here does nothing.
 */
object StoreUpdates {
    val readyToInstall: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
    fun attach(activity: ComponentActivity) = Unit
    fun install() = Unit
}
