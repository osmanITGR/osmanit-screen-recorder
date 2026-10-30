package com.osmanit.screenrecorder.calls

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Starts the watcher service on boot so calls are caught even before the user opens the app. Android 14+ refuses a
 * microphone-type foreground service started from BOOT_COMPLETED (it throws, and START_STICKY turned that into a
 * crash loop), so there the Calls tab starts the service the next time the app is opened instead.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        CallRecorderService.start(context)
    }
}
