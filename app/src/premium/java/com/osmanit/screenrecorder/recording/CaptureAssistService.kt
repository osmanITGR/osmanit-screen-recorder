package com.osmanit.screenrecorder.recording

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * Does nothing to the screen, reads no window content, and handles no events. Its only job is to exist in an
 * enabled state, because the audio policy keys its in-call capture exemption on the *uid* of an enabled
 * accessibility service (AudioService keeps an "array of Uids of valid accessibility services"), and this app
 * shares that uid. With it switched on, [InCallAudio.ASSISTED_SOURCE] keeps delivering microphone audio while
 * a call is running instead of silence.
 *
 * It is declared with no event types and no window-content capability, so the system grants it nothing beyond
 * being bound. The user switches it on in Settings and can switch it off at any time.
 */
class CaptureAssistService : AccessibilityService() {

    override fun onServiceConnected() {
        Log.i(TAG, "In-call capture assist connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    private companion object {
        const val TAG = "CaptureAssist"
    }
}
