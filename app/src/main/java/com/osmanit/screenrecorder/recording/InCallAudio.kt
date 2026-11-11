package com.osmanit.screenrecorder.recording

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.media.AudioManager
import android.media.MediaRecorder
import android.view.accessibility.AccessibilityManager

/**
 * Why a screen recording made during a call is silent, and the one way out of it that needs neither root nor a
 * system signature.
 *
 * Android's audio policy (AudioPolicyService::updateUidStates_l) silences a capture while the phone state is
 * MODE_IN_CALL or MODE_IN_COMMUNICATION unless the client is privileged. Two of its exemptions matter here:
 *
 *  - a client holding CAPTURE_AUDIO_OUTPUT (or CONCURRENT_AUDIO_RECORD_BYPASS) passes the call gate outright.
 *    Both are system permissions, so this needs the priv-app mount or Shizuku's shell uid - see the Calls tab.
 *  - a client whose uid belongs to an **enabled accessibility service**, while an accessibility uid is in the
 *    foreground, is allowed through with no call gate and no privacy-sensitive check at all - but only when it
 *    captures from VOICE_RECOGNITION or HOTWORD. Plain MIC does not qualify.
 *
 * So an app that ships an accessibility service the user has switched on, and records from VOICE_RECOGNITION,
 * keeps receiving microphone audio during a call. It is still the microphone: the far end is only there if the
 * call is on speakerphone. [MIC_SOURCE] is kept for everything else, because outside a call it is the better
 * tuned source and this exemption buys nothing.
 */
object InCallAudio {

    /** Ordinary recordings. Unprivileged, and silenced during a call. */
    const val MIC_SOURCE = MediaRecorder.AudioSource.MIC

    /** The one microphone source the audio policy lets an accessibility-service uid keep during a call. */
    const val ASSISTED_SOURCE = MediaRecorder.AudioSource.VOICE_RECOGNITION

    /**
     * True when this edition ships the accessibility service *and* the user has switched it on, so capture from
     * [ASSISTED_SOURCE] is exempt from call silencing. Re-read before every recording: the user can revoke it in
     * Settings at any time, and nothing notifies the app.
     */
    fun assistEnabled(context: Context): Boolean {
        val serviceClass = CaptureAssist.serviceClass ?: return false
        val manager = context.getSystemService(AccessibilityManager::class.java) ?: return false
        val enabled = try {
            manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        } catch (e: Exception) {
            // Some OEM builds throw out of this when accessibility is in a half-configured state
            return false
        }
        return enabled.orEmpty().any {
            val service = it.resolveInfo?.serviceInfo ?: return@any false
            service.packageName == context.packageName && service.name == serviceClass
        }
    }

    /** True while the device is in a phone or VoIP call, which is when capture gets silenced. */
    fun inCall(context: Context): Boolean {
        val mode = context.getSystemService(AudioManager::class.java)?.mode ?: return false
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
    }
}
