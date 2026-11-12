package com.osmanit.smsrelay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** After a reboot or an update of this app, make sure the 15-minute safety net is still scheduled. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        RelayJob.schedule(context.applicationContext)
    }
}
