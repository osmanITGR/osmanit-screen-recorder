package com.osmanit.screenrecorder.calls.shizuku

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/** Current Shizuku state, checked fresh each time rather than cached - the daemon can start/stop/be revoked anytime. */
enum class ShizukuState {
    /** Shizuku app/daemon isn't running - the user needs to open it and tap Start (root) or pair+start (no root). */
    NOT_RUNNING,

    /** Daemon is up but this app hasn't been granted access yet. */
    NEEDS_PERMISSION,

    /** Daemon is up and this app can bind a UserService. */
    READY,
}

object ShizukuAvailability {

    fun state(): ShizukuState {
        if (!Shizuku.pingBinder()) return ShizukuState.NOT_RUNNING
        return if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            ShizukuState.READY
        } else {
            ShizukuState.NEEDS_PERMISSION
        }
    }

    /** [onResult] receives true if the user granted access. Safe to call only when state() == NEEDS_PERMISSION. */
    fun requestPermission(onResult: (Boolean) -> Unit) {
        val listener = object : Shizuku.OnRequestPermissionResultListener {
            override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                if (requestCode != REQUEST_CODE) return
                Shizuku.removeRequestPermissionResultListener(this)
                onResult(grantResult == PackageManager.PERMISSION_GRANTED)
            }
        }
        Shizuku.addRequestPermissionResultListener(listener)
        Shizuku.requestPermission(REQUEST_CODE)
    }

    private const val REQUEST_CODE = 4242
}
