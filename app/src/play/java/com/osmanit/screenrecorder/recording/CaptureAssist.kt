package com.osmanit.screenrecorder.recording

/**
 * Play Store edition: no accessibility service. Google Play does not allow the accessibility API to be used for
 * capturing call audio, so this edition records the microphone the ordinary way and reports the silence honestly
 * when a call blocks it.
 *
 * What it can do is explain why - see [explainsInCallLimit]. It names no other edition and offers no way around
 * the limit: a Play app may neither point people at an APK of itself nor steer them to a purchase made outside
 * Google Play.
 */
object CaptureAssist {
    val serviceClass: String? = null

    /** True when this edition can only explain the call restriction, so the UI offers the explanation. */
    const val explainsInCallLimit = true
}
