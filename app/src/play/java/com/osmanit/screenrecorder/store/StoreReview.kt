package com.osmanit.screenrecorder.store

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.google.android.play.core.review.ReviewManagerFactory
import com.osmanit.screenrecorder.ads.FullScreenAds
import com.osmanit.screenrecorder.recording.RecorderState
import com.osmanit.screenrecorder.recording.RecorderStateHolder

/**
 * Asks for a Play rating with Google Play's own in-app review sheet, at a good moment: back in the app
 * after the third saved recording, never while recording. Play decides whether the sheet really shows and
 * caps how often, so this asks at most once every 60 days and three times in all. Nothing is offered in
 * return and there is no "do you like it?" question first: Play's rules forbid both.
 *
 * It waits a few seconds after the app comes back, and never asks while a full-screen ad is up, so the sheet
 * doesn't land on top of an ad or arrive as the user closes one.
 */
object StoreReview {

    private const val TAG = "StoreReview"
    private const val PREFS = "store_review"
    private const val KEY_SAVED = "saved_recordings"
    private const val KEY_ASKED_AT = "asked_at"
    private const val KEY_ASKS = "asks"
    private const val MIN_SAVED = 3
    private const val MAX_ASKS = 3
    private const val ASK_AGAIN_AFTER_MS = 60L * 24 * 60 * 60 * 1000
    private const val SETTLE_MS = 4_000L

    private val main = Handler(Looper.getMainLooper())

    /** Called by the recorder each time a recording is saved. */
    fun recordingSaved(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_SAVED, prefs.getInt(KEY_SAVED, 0) + 1).apply()
    }

    /** Call from the activity's onCreate. */
    fun attach(activity: ComponentActivity) {
        val ask = Runnable { maybeAsk(activity) }
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                main.removeCallbacks(ask)
                main.postDelayed(ask, SETTLE_MS)
            }

            override fun onPause(owner: LifecycleOwner) = main.removeCallbacks(ask)
        })
    }

    private fun maybeAsk(activity: ComponentActivity) {
        if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        if (FullScreenAds.busy) return
        if (RecorderStateHolder.state.value !is RecorderState.Idle) return
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getInt(KEY_SAVED, 0) < MIN_SAVED) return
        val asks = prefs.getInt(KEY_ASKS, 0)
        if (asks >= MAX_ASKS) return
        if (System.currentTimeMillis() - prefs.getLong(KEY_ASKED_AT, 0) < ASK_AGAIN_AFTER_MS) return

        val manager = ReviewManagerFactory.create(activity)
        manager.requestReviewFlow()
            .addOnSuccessListener { info ->
                // The user may have left while Play answered; ask another time rather than spend an ask on nobody
                if (activity.isFinishing || activity.isDestroyed || FullScreenAds.busy ||
                    !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                ) return@addOnSuccessListener
                // Counted only once Play has a sheet to offer, so a failed request doesn't spend one of the asks
                prefs.edit().putLong(KEY_ASKED_AT, System.currentTimeMillis()).putInt(KEY_ASKS, asks + 1).apply()
                manager.launchReviewFlow(activity, info)
            }
            // A copy not installed from Play has no review flow: stay quiet
            .addOnFailureListener { Log.i(TAG, "No review flow: ${it.message}") }
    }
}
