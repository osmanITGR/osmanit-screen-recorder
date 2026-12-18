package com.osmanit.screenrecorder.store

import android.content.Context
import androidx.activity.ComponentActivity

/** Premium edition: not on Google Play, so there is no Play rating to ask for. Everything here does nothing. */
object StoreReview {
    fun recordingSaved(context: Context) = Unit
    fun attach(activity: ComponentActivity) = Unit
}
