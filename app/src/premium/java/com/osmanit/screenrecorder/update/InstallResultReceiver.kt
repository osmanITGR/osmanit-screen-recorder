package com.osmanit.screenrecorder.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import android.widget.Toast
import com.osmanit.screenrecorder.R

/**
 * The other half of [PremiumUpdater.install]. Committing a session does not install anything by itself: the
 * system answers with STATUS_PENDING_USER_ACTION and an intent, and that intent is the install screen the user
 * confirms. Launching it is this receiver's job; everything else here is just reporting the result.
 */
class InstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") // typed getParcelableExtra is API 33+, and this must work from 24
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm == null) {
                    toast(context, R.string.update_error_install)
                    return
                }
                // Started from the user's own tap on Update, so this is not a background activity start
                runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure {
                        Log.w(TAG, "Could not show the installer", it)
                        toast(context, R.string.update_error_install)
                    }
            }
            PackageInstaller.STATUS_SUCCESS -> Log.i(TAG, "Update installed")
            // The user declining is not a failure worth shouting about; anything else is
            PackageInstaller.STATUS_FAILURE_ABORTED -> Log.i(TAG, "Update cancelled by the user")
            else -> {
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                Log.w(TAG, "Install failed with status $status: $message")
                toast(context, R.string.update_error_install)
            }
        }
    }

    private fun toast(context: Context, messageRes: Int) {
        Toast.makeText(context, messageRes, Toast.LENGTH_LONG).show()
    }

    private companion object {
        const val TAG = "InstallResult"
    }
}
