package com.osmanit.smsrelay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same rule the website applies in buy/sms.php: only bKash and Nagad themselves count. */
class RelayTest {

    @Test
    fun `bKash and Nagad sender names count, however the phone spells them`() {
        listOf("bKash", "BKASH", "bkash", "NAGAD", "Nagad", "b-Kash").forEach { assertTrue(it, Relay.isPaymentSender(it)) }
    }

    @Test
    fun `ordinary numbers and look-alikes do not`() {
        listOf("+8801712345678", "01712345678", "bKashOffer", "MyNagad", "", null, "16247")
            .forEach { assertFalse(it.toString(), Relay.isPaymentSender(it)) }
    }
}
