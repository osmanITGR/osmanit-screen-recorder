package com.osmanit.smsrelay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import kotlin.concurrent.thread

/**
 * Hears every SMS the moment it arrives, on either SIM. A long SMS comes in several parts; they are joined back
 * into one message per sender before anything else happens. Only bKash and Nagad are kept.
 */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val messages = parts.filterNotNull()
            .groupBy { it.originatingAddress.orEmpty() }
            .filterKeys { Relay.isPaymentSender(it) }
        if (messages.isEmpty()) return

        val app = context.applicationContext
        var added = false
        for ((from, pieces) in messages) {
            val text = pieces.joinToString("") { it.messageBody.orEmpty() }
            val at = pieces.first().timestampMillis
            if (Relay.enqueue(app, from, text, at)) added = true
        }
        if (!added) return

        // Deliver now, while the system keeps us awake for this broadcast; whatever fails waits for RelayJob
        val pending = goAsync()
        thread(name = "SmsRelay") {
            try {
                Relay.flush(app)
            } finally {
                RelayJob.schedule(app)
                pending.finish()
            }
        }
    }
}
