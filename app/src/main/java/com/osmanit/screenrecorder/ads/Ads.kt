package com.osmanit.screenrecorder.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
 */
object Ads {

    const val enabled = true

    private const val TAG = "Ads"
    private val started = AtomicBoolean(false)

    private val _privacyOptionsRequired = MutableStateFlow(false)

    /**
     * True when the user is somewhere a consent law applies (the EEA, UK, Switzerland, some US states) and so
     * must be able to revisit their ad choices from inside the app. Settings shows its entry only then.
     */
    val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired.asStateFlow()

    /** Empty when the edition has no banner unit. An unconfigured build carries the SDK but shows nothing. */
    private fun unitId(context: Context): String = context.getString(R.string.admob_banner_unit_id).trim()
    private fun appOpenUnitId(context: Context) = context.getString(R.string.admob_app_open_unit_id).trim()
    private fun interstitialUnitId(context: Context) = context.getString(R.string.admob_interstitial_unit_id).trim()

    /**
     * Asks for consent where the law requires it, then starts the SDK. Safe to call more than once; only
     * the first call does anything. Everything here fails quietly: an ad that cannot load is a blank space,
     * never an error in the user's way. [activity] is the main screen, the only one full-screen ads may cover;
     * call this from its onCreate, before it starts.
     */
    fun start(activity: Activity) {
        val appOpen = appOpenUnitId(activity)
        val interstitial = interstitialUnitId(activity)
        if (unitId(activity).isEmpty() && appOpen.isEmpty() && interstitial.isEmpty()) return
        FullScreenAds.install(activity, appOpen, interstitial)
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

    private fun refreshPrivacyOptions(consent: ConsentInformation) {
        _privacyOptionsRequired.value =
            consent.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    private fun startSdk(context: Context, consent: ConsentInformation) {
        // canRequestAds() is false while a required consent form is still unanswered
        if (!consent.canRequestAds()) return
        if (!started.compareAndSet(false, true)) return
        runCatching { MobileAds.initialize(context) { FullScreenAds.onSdkReady() } }
            .onFailure { Log.w(TAG, "Ads SDK would not start", it) }
    }

    /**
     * An adaptive banner, as wide as the screen. Renders nothing at all when ads are not configured, while
     * a recording is running, or in a preview.
     */
    @Composable
    fun Banner(modifier: Modifier = Modifier) {
        if (LocalInspectionMode.current) return
        val context = LocalContext.current
        val unit = unitId(context)
        if (unit.isEmpty()) return

        val state by RecorderStateHolder.state.collectAsStateWithLifecycle()
        if (state !is RecorderState.Idle) return

        val widthDp = LocalConfiguration.current.screenWidthDp
        AndroidView(
            modifier = modifier.fillMaxWidth(),
            factory = { viewContext ->
                AdView(viewContext).apply {
                    adUnitId = unit
                    setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(viewContext, widthDp))
                    runCatching { loadAd(AdRequest.Builder().build()) }
                        .onFailure { Log.w(TAG, "Banner would not load", it) }
                }
            },
            // Compose may reuse the view across recompositions; nothing to update, the SDK refreshes itself
            update = {},
            onRelease = { it.destroy() },
        )
    }
}
