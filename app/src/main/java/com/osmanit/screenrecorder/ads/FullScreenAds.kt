package com.osmanit.screenrecorder.ads

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.appopen.AppOpenAd
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.osmanit.screenrecorder.recording.RecorderEvent
import com.osmanit.screenrecorder.recording.RecorderState
import com.osmanit.screenrecorder.recording.RecorderStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * The two full-screen formats, which earn many times what a banner does:
 *
 *  - **App open**, as the app comes to the front: on launch, or on returning after being away a while.
 *  - **Interstitial**, after a recording has been saved, and on switching tabs in the bottom bar: the natural
 *    breaks between one task and the next.
 *
 * They keep the same two rules as the banner (see [Ads]), plus a few of their own so they never feel like an
 * ambush:
 *
 *  - Shown only over the app's own main screen, and only while the recorder is idle. Nothing here ever draws
 *    over another app, and nothing can end up inside a video.
 *  - Only within a few seconds of the moment that earns them (opening the app, a recording being saved, or
 *    coming back to the app after one was). An ad that loads late is kept for next time instead of jumping
 *    out at someone already using the app.
 *  - A cold start has nothing loaded yet, and asking for consent, starting the SDK and fetching the ad take
 *    longer than those few seconds, so the app open ad almost never made it. So a cold start covers the app
 *    with a loading screen ([waiting], drawn by [Ads.OpeningCover]) for up to [COLD_START_WAIT_MS]: the ad
 *    takes its place the moment it arrives, and if it doesn't, the cover lifts and the ad is kept for next time.
 *  - At most one full-screen ad a minute, whichever kind.
 *
 * Everything runs on the main thread: lifecycle callbacks, the ads SDK's callbacks and [scope] all do.
 */
internal object FullScreenAds {

    private const val TAG = "FullScreenAds"

    /** No full-screen ad sooner than this after the last one, of either kind. Survives restarts. */
    private const val MIN_GAP_MS = 60_000L

    /** Coming back counts as "opening the app" only after being away at least this long, so returning from
     *  a permission screen, the share sheet or a video player doesn't earn an ad. */
    private const val MIN_AWAY_MS = 60_000L

    /** How long after the moment that earns an ad it may still appear. Past this the user is busy. */
    private const val SHOW_WINDOW_MS = 3_000L

    /** How long a cold start waits behind the loading screen for its app open ad. Measured on a phone: about
     *  1.5 s to start the SDK and up to 5 s more to fetch the ad, so 5 s missed it by a hair. */
    private const val COLD_START_WAIT_MS = 8_000L

    /** How long after a recording is saved coming back to the app still counts as the break after it. */
    private const val SAVED_WINDOW_MS = 10 * 60_000L

    /** AdMob's own limits on how long a loaded ad may be kept before it must be shown or dropped. */
    private const val APP_OPEN_TTL_MS = 4 * 3_600_000L
    private const val INTERSTITIAL_TTL_MS = 3_600_000L

    private const val PREFS = "full_screen_ads"
    private const val KEY_LAST_SHOWN = "last_shown_wall_ms"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var installed = false
    private var sdkReady = false
    private lateinit var app: Application
    private lateinit var prefs: SharedPreferences
    private lateinit var host: Class<out Activity>
    private var appOpenUnit = ""
    private var interstitialUnit = ""

    // Where the user is. Times are SystemClock.elapsedRealtime().
    private var hostResumed: WeakReference<Activity>? = null
    private var hostResumedAt = 0L
    private var startedActivities = 0
    private var everInFront = false
    private var awaySince = 0L

    // What has been earned
    private var openedAt: Long? = null
    private var openWindowMs = SHOW_WINDOW_MS
    private var savedAt: Long? = null
    private var showing = false

    // What is loaded
    private var appOpen: AppOpenAd? = null
    private var appOpenLoadedAt = 0L
    private var appOpenLoading = false
    private var interstitial: InterstitialAd? = null
    private var interstitialLoadedAt = 0L
    private var interstitialLoading = false

    private val _waiting = MutableStateFlow(false)
    private var waitTimeout: Job? = null

    /** True while a cold start is holding the loading screen up for its app open ad. */
    val waiting: StateFlow<Boolean> = _waiting.asStateFlow()

    private fun now() = SystemClock.elapsedRealtime()

    private fun gapAllows() = System.currentTimeMillis() - prefs.getLong(KEY_LAST_SHOWN, 0L) >= MIN_GAP_MS

    private fun startWaiting() {
        _waiting.value = true
        waitTimeout?.cancel()
        waitTimeout = scope.launch {
            delay(COLD_START_WAIT_MS)
            stopWaiting()
        }
    }

    private fun stopWaiting() {
        waitTimeout?.cancel()
        waitTimeout = null
        _waiting.value = false
    }

    /**
     * Starts watching for the moments above. [activity] is the app's main screen, the only place these ads
     * appear; it must not have started yet, so its arrival counts as the app opening. Safe to call more than
     * once: only the first call does anything, and nothing at all happens without a unit configured.
     */
    fun install(activity: Activity, appOpenUnit: String, interstitialUnit: String) {
        if (installed || (appOpenUnit.isEmpty() && interstitialUnit.isEmpty())) return
        installed = true
        this.app = activity.application
        this.host = activity.javaClass
        this.appOpenUnit = appOpenUnit
        this.interstitialUnit = interstitialUnit

        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        app.registerActivityLifecycleCallbacks(lifecycle)
        scope.launch {
            RecorderStateHolder.events.filterIsInstance<RecorderEvent.Saved>().collect { onRecordingSaved() }
        }
        // The service says "saved" a moment before it says "idle"; the ad waits for the second
        scope.launch {
            RecorderStateHolder.state.collect { if (it == RecorderState.Idle) maybeShow() else stopWaiting() }
        }
    }

    /** Ads can't be requested this session (consent declined, or the SDK would not start): lift the cover. */
    fun onSdkUnavailable() {
        if (!sdkReady) stopWaiting()
    }

    /** The SDK has started (consent permitting). Loads both formats so they are ready when needed. */
    fun onSdkReady() {
        if (!installed) return
        sdkReady = true
        loadAppOpen()
        loadInterstitial()
        maybeShow()
    }

    private fun onRecordingSaved() {
        if (interstitialUnit.isEmpty()) return
        savedAt = now()
        // The break after a recording takes the place of an app open ad, never adds to it
        openedAt = null
        loadInterstitial()
        maybeShow()
    }

    /**
     * The user switched tabs: a break between tasks. Shows an interstitial if one is ready and the last
     * full-screen ad was at least [MIN_GAP_MS] ago; otherwise only makes sure one is on its way for next time.
     */
    fun onTabChanged() {
        if (!installed || !sdkReady || showing || interstitialUnit.isEmpty()) return
        val activity = hostResumed?.get() ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        if (RecorderStateHolder.state.value != RecorderState.Idle || !gapAllows()) return
        val ad = interstitial?.takeIf { now() - interstitialLoadedAt < INTERSTITIAL_TTL_MS }
        if (ad == null) {
            loadInterstitial()
            return
        }
        interstitial = null
        ad.fullScreenContentCallback = ShowCallback { loadInterstitial() }
        show(activity) { ad.show(it) }
    }

    private fun onComingToFront() {
        val t = now()
        savedAt?.let { if (t - it > SAVED_WINDOW_MS) savedAt = null }
        val coldStart = !everInFront
        val earned = coldStart || t - awaySince >= MIN_AWAY_MS
        everInFront = true
        if (earned && savedAt == null) {
            openedAt = t
            // A warm return usually finds the ad already loaded; a cold start has to fetch it first
            openWindowMs = if (coldStart) COLD_START_WAIT_MS else SHOW_WINDOW_MS
            val ready = appOpen != null && t - appOpenLoadedAt < APP_OPEN_TTL_MS
            if (coldStart && !ready && appOpenUnit.isNotEmpty() && gapAllows() &&
                RecorderStateHolder.state.value == RecorderState.Idle
            ) startWaiting()
        }
        // Refill whatever has gone stale while the app was away
        loadAppOpen()
        loadInterstitial()
    }

    private fun maybeShow() {
        if (!installed || !sdkReady || showing) return
        val activity = hostResumed?.get() ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        if (RecorderStateHolder.state.value != RecorderState.Idle) return

        val t = now()
        savedAt?.let { if (t - it > SAVED_WINDOW_MS) savedAt = null }
        openedAt?.let { if (t - it > openWindowMs) openedAt = null }
        val saved = savedAt
        val opened = openedAt
        if (saved == null && opened == null) return
        if (!gapAllows()) return

        if (saved != null) {
            // Right after the save if the user is here, or right as they come back to the app after it
            if (t - maxOf(saved, hostResumedAt) > SHOW_WINDOW_MS) return
            val ad = interstitial?.takeIf { t - interstitialLoadedAt < INTERSTITIAL_TTL_MS } ?: return
            interstitial = null
            savedAt = null
            openedAt = null
            ad.fullScreenContentCallback = ShowCallback { loadInterstitial() }
            show(activity) { ad.show(it) }
        } else {
            val ad = appOpen?.takeIf { t - appOpenLoadedAt < APP_OPEN_TTL_MS } ?: return
            appOpen = null
            openedAt = null
            ad.fullScreenContentCallback = ShowCallback { loadAppOpen() }
            show(activity) { ad.show(it) }
        }
    }

    private fun show(activity: Activity, present: (Activity) -> Unit) {
        showing = true
        runCatching { present(activity) }.onFailure {
            Log.w(TAG, "Could not show", it)
            showing = false
            stopWaiting()
        }
    }

    private class ShowCallback(private val reload: () -> Unit) : FullScreenContentCallback() {
        override fun onAdShowedFullScreenContent() {
            prefs.edit().putLong(KEY_LAST_SHOWN, System.currentTimeMillis()).apply()
            // The ad covers the app now, so the loading screen under it can go
            stopWaiting()
        }

        override fun onAdDismissedFullScreenContent() {
            showing = false
            stopWaiting()
            reload()
        }

        override fun onAdFailedToShowFullScreenContent(error: AdError) {
            Log.w(TAG, "Failed to show: ${error.message}")
            showing = false
            stopWaiting()
            reload()
        }
    }

    private fun loadAppOpen() {
        if (appOpenUnit.isEmpty() || !sdkReady || appOpenLoading) return
        if (appOpen != null && now() - appOpenLoadedAt < APP_OPEN_TTL_MS) return
        appOpenLoading = true
        runCatching {
            AppOpenAd.load(app, appOpenUnit, AdRequest.Builder().build(), object : AppOpenAd.AppOpenAdLoadCallback() {
                override fun onAdLoaded(ad: AppOpenAd) {
                    appOpenLoading = false
                    appOpen = ad
                    appOpenLoadedAt = now()
                    maybeShow()
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    appOpenLoading = false
                    Log.w(TAG, "App open ad did not load: ${error.message}")
                    // No fill or no network: nothing is coming, so don't keep the user waiting for it
                    stopWaiting()
                }
            })
        }.onFailure {
            appOpenLoading = false
            stopWaiting()
            Log.w(TAG, "App open ad would not load", it)
        }
    }

    private fun loadInterstitial() {
        if (interstitialUnit.isEmpty() || !sdkReady || interstitialLoading) return
        if (interstitial != null && now() - interstitialLoadedAt < INTERSTITIAL_TTL_MS) return
        interstitialLoading = true
        runCatching {
            InterstitialAd.load(app, interstitialUnit, AdRequest.Builder().build(), object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    interstitialLoading = false
                    interstitial = ad
                    interstitialLoadedAt = now()
                    maybeShow()
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    interstitialLoading = false
                    Log.w(TAG, "Interstitial did not load: ${error.message}")
                }
            })
        }.onFailure {
            interstitialLoading = false
            Log.w(TAG, "Interstitial would not load", it)
        }
    }

    private val lifecycle = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
            if (startedActivities++ == 0) onComingToFront()
        }

        override fun onActivityStopped(activity: Activity) {
            // A rotation passes through zero too; it is over in milliseconds, far short of MIN_AWAY_MS
            if (--startedActivities <= 0) {
                startedActivities = 0
                awaySince = now()
            }
        }

        override fun onActivityResumed(activity: Activity) {
            if (activity.javaClass != host) return
            hostResumed = WeakReference(activity)
            hostResumedAt = now()
            maybeShow()
        }

        override fun onActivityPaused(activity: Activity) {
            if (hostResumed?.get() === activity) hostResumed = null
            // Leaving for anything but the ad itself (a shortcut's capture screen, another app) ends the wait
            if (activity.javaClass == host && !showing) stopWaiting()
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }
}
