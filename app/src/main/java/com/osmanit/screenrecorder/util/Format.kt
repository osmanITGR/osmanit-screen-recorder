package com.osmanit.screenrecorder.util

import java.util.Locale

object Format {

    /** "05:09" under an hour, "1:05:09" from an hour on. */
    fun duration(ms: Long, locale: Locale = Locale.getDefault()): String {
        val totalSeconds = (ms / 1000).coerceAtLeast(0)
        val hours = totalSeconds / 3600
        val minutes = totalSeconds % 3600 / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(locale, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(locale, "%02d:%02d", minutes, seconds)
        }
    }

    fun size(bytes: Long, locale: Locale = Locale.getDefault()): String {
        val kb = 1024.0
        val mb = kb * 1024
        val gb = mb * 1024
        return when {
            bytes >= gb -> String.format(locale, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(locale, "%.1f MB", bytes / mb)
            else -> String.format(locale, "%d KB", (bytes / kb).toLong().coerceAtLeast(if (bytes > 0) 1 else 0))
        }
    }
}
