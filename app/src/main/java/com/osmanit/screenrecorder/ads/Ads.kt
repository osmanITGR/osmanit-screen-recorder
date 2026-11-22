package com.osmanit.screenrecorder.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentDebugSettings
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.recording.RecorderState
import com.osmanit.screenrecorder.recording.RecorderStateHolder
import com.osmanit.screenrecorder.theme.Gold
import com.osmanit.screenrecorder.theme.Ink
import com.osmanit.screenrecorder.theme.Midnight
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Ads. Each edition has its own AdMob app and ad units (see social.properties), and shows nothing until
 * they are set. Only the Play edition sets them: the premium edition isn't on a store, which keeps it on AdMob's
 * limited ad serving, so it ships ad-free and everything here stays inert in that build. The banner lives here;
 * the app open and interstitial ads live in [FullScreenAds] and keep the same two rules.
 *
 * Two rules shape where they are allowed to appear, and both come from this app in particular:
 *
 *  - **Never over another app.** The floating bubble, the countdown and the drawing tools all draw on top
 *    of whatever the user is doing. An ad there would be an ad outside our own UI, which AdMob forbids.
 *  - **Never while recording.** Anything on screen is being written into the user's video. An ad would be
 *    baked into the file they keep, and would count as an impression nobody chose to see.
 *
 * So banners live on the screens people read - the recordings list and settings - and [Banner] takes itself
 * off screen the moment a recording starts.
 *
 * Speed: the SDK starts as soon as consent allows (straight away when consent from an earlier session still
 * holds, instead of after a network round trip), and one banner is loaded the moment it does and then moved
 * between screens, so a banner is already filled when the user reaches one instead of starting to load then.
 */
object Ads {

    const val enabled = true

    private const val TAG = "Ads"
    private val started = AtomicBoolean(false)
    private val main = Handler(Looper.getMainLooper())

    private val _privacyOptionsRequired = MutableStateFlow(false)

    /**
     * True when the user is somewhere a consent law applies (the EEA, UK, Switzerland, some US states) and so
     * must be able to revisit their ad choices from inside the app. Settings shows its entry only then.
     */
    val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired.asStateFlow()

    /** True once consent allows ads and the SDK has been started. No ad is requested before that. */
    private val sdkStarted = MutableStateFlow(false)

    // The one banner, kept loaded and moved to whichever screen shows it. Main thread only.
    private var banner: AdView? = null
    private var bannerOwner: WeakReference<Activity>? = null
    private var bannerWidthDp = 0
    private var host: WeakReference<Activity>? = null

    /** Empty when the edition has no banner unit. An unconfigured build carries the SDK but shows nothing. */
    private fun unitId(context: Context): String = context.getString(R.string.admob_banner_unit_id).trim()
    private fun appOpenUnitId(context: Context) = context.getString(R.string.admob_app_open_unit_id).trim()
    private fun interstitialUnitId(context: Context) = context.getString(R.string.admob_interstitial_unit_id).trim()

    /**
     * Asks for consent where the law requires it, then starts the SDK. Safe to call more than once; only
     * the first call starts anything. Everything here fails quietly: an ad that cannot load is a blank space,
     * never an error in the user's way. [activity] is the main screen, the only one full-screen ads may cover;
     * call this from its onCreate, before it starts.
     */
    fun start(activity: Activity) {
        val appOpen = appOpenUnitId(activity)
        val interstitial = interstitialUnitId(activity)
        if (unitId(activity).isEmpty() && appOpen.isEmpty() && interstitial.isEmpty()) return
        host = WeakReference(activity)
        FullScreenAds.install(activity, appOpen, interstitial)
        // A recreated main screen (rotation, say) gets its banner ready as well
        if (sdkStarted.value) preloadBanner()
        val consent = UserMessagingPlatform.getConsentInformation(activity)
        val params = ConsentRequestParameters.Builder()
            .setConsentDebugSettings(ConsentDebugSettings.Builder(activity).build())
            .build()
        consent.requestConsentInfoUpdate(
            activity,
            params,
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { error ->
                    if (error != null) Log.w(TAG, "Consent form: ${error.message}")
                    refreshPrivacyOptions(consent)
                    startSdk(activity, consent)
                }
            },
            { error ->
                Log.w(TAG, "Consent info: ${error.message}")
                startSdk(activity, consent)
            },
        )
        // Consent given in an earlier session still holds: start now rather than after the round trip above
        if (consent.canRequestAds()) startSdk(activity, consent)
    }

    /**
     * Opens Google's form for changing or withdrawing ad consent. The consent message tells EEA users they can
     * do this from the app, and a US-states message is reachable only this way, so Settings links here.
     */
    fun showPrivacyOptions(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { error ->
            if (error != null) Log.w(TAG, "Privacy options: ${error.message}")
            val consent = UserMessagingPlatform.getConsentInformation(activity)
            refreshPrivacyOptions(consent)
            // Someone who first declined and now agrees can see ads from here on
            startSdk(activity, consent)
        }
    }

    /** The user moved to another tab in the bottom bar. May show an interstitial; see [FullScreenAds]. */
    fun onTabChanged() = FullScreenAds.onTabChanged()

    private fun refreshPrivacyOptions(consent: ConsentInformation) {
        _privacyOptionsRequired.value =
            consent.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    private fun startSdk(context: Context, consent: ConsentInformation) {
        // canRequestAds() is false while a required consent form is still unanswered, or after a refusal
        if (!consent.canRequestAds()) {
            FullScreenAds.onSdkUnavailable()
            return
        }
        if (!started.compareAndSet(false, true)) return
        val app = context.applicationContext
        // Google asks for initialize() off the main thread; it returns at once and finishes in the background.
        // Without mediation, ads may be requested as soon as it has been called.
        Thread {
            val ok = runCatching { MobileAds.initialize(app) {} }
                .onFailure { Log.w(TAG, "Ads SDK would not start", it) }
                .isSuccess
            main.post {
                if (ok) {
                    sdkStarted.value = true
                    FullScreenAds.onSdkReady()
                    preloadBanner()
                } else {
                    FullScreenAds.onSdkUnavailable()
                }
            }
        }.start()
    }

    private fun preloadBanner() {
        val activity = host?.get() ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        bannerFor(activity, activity.resources.configuration.screenWidthDp)
    }

    /** The shared banner for [activity] at [widthDp], loading a new one if there is none for them yet. */
    private fun bannerFor(activity: Activity, widthDp: Int): AdView? {
        if (!sdkStarted.value) return null
        val unit = unitId(activity)
        if (unit.isEmpty()) return null
        banner?.let { if (bannerOwner?.get() === activity && bannerWidthDp == widthDp) return it }
        dropBanner()
        val view = runCatching {
            AdView(activity).apply {
                adUnitId = unit
                setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity, widthDp))
                loadAd(AdRequest.Builder().build())
            }
        }.onFailure { Log.w(TAG, "Banner would not load", it) }.getOrNull() ?: return null
        banner = view
        bannerOwner = WeakReference(activity)
        bannerWidthDp = widthDp
        // The banner holds its screen; let both go together
        (activity as? LifecycleOwner)?.lifecycle?.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                if (banner === view) dropBanner()
            }
        })
        return view
    }

    private fun dropBanner() {
        val view = banner ?: return
        banner = null
        bannerOwner = null
        (view.parent as? ViewGroup)?.removeView(view)
        runCatching { view.destroy() }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    /**
     * An adaptive banner, as wide as the screen. Renders nothing at all when ads are not configured, before
     * consent allows them, while a recording is running, or in a preview.
     */
    @Composable
    fun Banner(modifier: Modifier = Modifier) {
        if (LocalInspectionMode.current) return
        val context = LocalContext.current
        if (unitId(context).isEmpty()) return
        val activity = context.findActivity() ?: return

        val ready by sdkStarted.collectAsStateWithLifecycle()
        if (!ready) return
        val state by RecorderStateHolder.state.collectAsStateWithLifecycle()
        if (state !is RecorderState.Idle) return

        val widthDp = LocalConfiguration.current.screenWidthDp
        AndroidView(
            modifier = modifier.fillMaxWidth(),
            factory = { viewContext -> FrameLayout(viewContext) },
            // Moves the shared banner here. During a screen change the arriving screen takes it from the
            // leaving one, which is on its way out anyway.
            update = { frame ->
                val ad = bannerFor(activity, widthDp) ?: return@AndroidView
                if (ad.parent !== frame) {
                    (ad.parent as? ViewGroup)?.removeView(ad)
                    frame.removeAllViews()
                    frame.addView(ad)
                    ad.resume()
                }
            },
            // The banner outlives the screen: it is only taken off, never destroyed, here
            onRelease = { frame ->
                val ad = banner
                if (ad != null && ad.parent === frame) ad.pause()
                frame.removeAllViews()
            },
        )
    }

    /**
     * The loading screen a cold start shows while it waits a few seconds for its app open ad (see
     * [FullScreenAds]). Draw it over the whole app; it is nothing at all the rest of the time, and in an
     * edition without ads it never appears.
     */
    @Composable
    fun OpeningCover() {
        if (LocalInspectionMode.current) return
        val waiting by FullScreenAds.waiting.collectAsStateWithLifecycle()
        AnimatedVisibility(visible = waiting, enter = EnterTransition.None, exit = fadeOut()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Midnight)
                    // Nothing under the cover can be tapped while it is up
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Image(
                        painter = painterResource(R.mipmap.ic_launcher_foreground),
                        contentDescription = null,
                        modifier = Modifier.size(160.dp),
                    )
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = Ink,
                    )
                    CircularProgressIndicator(color = Gold, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                }
            }
        }
    }
}
