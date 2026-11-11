package com.osmanit.screenrecorder.usage

import android.content.Context

/**
 * Play edition: sends nothing. Google Play Console already counts this edition's installs and active users, so
 * there is no reason for it to report anything of its own.
 */
object UsagePing {
    fun maybeSend(context: Context) = Unit
}
