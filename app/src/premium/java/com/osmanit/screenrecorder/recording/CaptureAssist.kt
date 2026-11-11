package com.osmanit.screenrecorder.recording

/** Premium edition: ships [CaptureAssistService], so in-call audio capture can be unlocked without root. */
object CaptureAssist {
    val serviceClass: String? = CaptureAssistService::class.java.name

    /** Nothing to explain away: this edition can lift the restriction once the user switches the service on. */
    const val explainsInCallLimit = false
}
