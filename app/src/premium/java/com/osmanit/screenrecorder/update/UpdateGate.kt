package com.osmanit.screenrecorder.update

import android.content.Context
import androidx.annotation.WorkerThread
import androidx.core.content.edit

/**
 * Mandatory updates. The site's update.json may carry a `minVersionCode`; any copy older than that is stopped
 * at a full-screen "update required" page until it updates (see AccessGate).
 *
 * The floor is remembered on the phone once seen, so going offline doesn't get around it. It is only ever
 * replaced by a newer reading from the site, which can lower it again as well as raise it.
 */
object UpdateGate {

    private const val PREFS = "update_gate"
    private const val KEY_MIN = "min_version_code"

    /** True when this copy is older than the last floor the site announced. */
    fun isRequired(context: Context): Boolean =
        prefs(context).getLong(KEY_MIN, 0L) > PremiumUpdater.installedVersionCode(context)

    /** Asks the site for the current floor. Network trouble leaves the remembered one as it was. */
    @WorkerThread
    fun refresh(context: Context): PremiumUpdater.Release? =
        (PremiumUpdater.check(context) as? PremiumUpdater.Outcome.Available)?.release

    internal fun record(context: Context, minVersionCode: Long) {
        prefs(context).edit { putLong(KEY_MIN, minVersionCode) }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
