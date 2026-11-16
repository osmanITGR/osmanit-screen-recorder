package com.osmanit.screenrecorder.calls

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.calls.shizuku.ShizukuAvailability
import com.osmanit.screenrecorder.calls.shizuku.ShizukuCallRecordingEngine
import com.osmanit.screenrecorder.calls.shizuku.ShizukuState
import com.osmanit.screenrecorder.settings.CallRecordRule
import com.osmanit.screenrecorder.settings.SettingsRepository
import com.osmanit.screenrecorder.ui.AppAccess
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.util.concurrent.Executors

/**
 * Watches call state via [TelephonyManager] and records audio for the duration of each call. Only produces
 * non-silent audio when this APK is installed as a priv-app with android.permission.CAPTURE_AUDIO_OUTPUT
 * granted (see the Magisk module in /magisk-module) - on a normal install it will "record" pure silence,
 * same as any other app, because the restriction this whole project exists to route around is enforced by
 * the audio HAL, not by a checkable permission.
 */
class CallRecorderService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private class Session(val engine: CallRecordingBackend, val output: CallOutputFile)

    // Main-thread state. A call can end while the worker is still setting up, so "starting" is tracked separately
    // from "recording"; without it that stop was lost and the recording ran on until the next call.
    private var session: Session? = null
    private var starting = false
    private var stopAfterStart = false
    private var destroyed = false
    private var currentNumber: String? = null
    private var listening = false

    private val telephonyManager get() = getSystemService(TelephonyManager::class.java)

    @RequiresApi(Build.VERSION_CODES.S)
    private val telephonyCallback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
        override fun onCallStateChanged(state: Int) = handleCallState(state)
    }

    @Suppress("DEPRECATION")
    private val legacyListener = object : android.telephony.PhoneStateListener() {
        @Deprecated("Deprecated in Java", ReplaceWith("androidx replacement not used below API 31"))
        override fun onCallStateChanged(state: Int, phoneNumber: String?) {
            currentNumber = phoneNumber
            handleCallState(state)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        if (!enterForeground()) {
            stopSelf()
            return
        }
        registerListener()
        listening = true
    }

    // Not sticky once the system has refused us, or it would keep restarting the service only to be refused again
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = if (listening) START_STICKY else START_NOT_STICKY

    override fun onDestroy() {
        if (listening) unregisterListener()
        stopRecordingIfActive()
        destroyed = true
        worker.shutdown()
        super.onDestroy()
    }

    /** False when the system won't allow a microphone foreground service right now, e.g. a background restart on 12+. */
    private fun enterForeground(): Boolean = try {
        ServiceCompat.startForeground(this, NOTIFICATION_ID, idleNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        true
    } catch (e: IllegalStateException) { // ForegroundServiceStartNotAllowedException on 12+
        Log.w(TAG, "Foreground service start refused; stopping", e)
        false
    } catch (e: SecurityException) { // 14+: missing while-in-use eligibility for the microphone type
        Log.w(TAG, "Foreground service start refused; stopping", e)
        false
    }

    private fun registerListener() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            telephonyManager.registerTelephonyCallback(mainExecutor, telephonyCallback)
        } else {
            @Suppress("DEPRECATION")
            telephonyManager.listen(legacyListener, android.telephony.PhoneStateListener.LISTEN_CALL_STATE)
        }
    }

    private fun unregisterListener() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            telephonyManager.unregisterTelephonyCallback(telephonyCallback)
        } else {
            @Suppress("DEPRECATION")
            telephonyManager.listen(legacyListener, android.telephony.PhoneStateListener.LISTEN_NONE)
        }
    }

    private fun handleCallState(state: Int) {
        when (state) {
            TelephonyManager.CALL_STATE_OFFHOOK -> mainHandler.post(::startRecording)
            TelephonyManager.CALL_STATE_IDLE -> mainHandler.post(::onCallEnded)
        }
    }

    private fun startRecording() {
        if (session != null || starting) return
        // A plan can end while the watcher is running; from then on calls go unrecorded until it is renewed
        if (!AppAccess.isOpen(this)) return
        starting = true
        stopAfterStart = false
        val label = currentNumber
        val repository = SettingsRepository(this)
        worker.execute {
            val prepared = try {
                prepareSession(repository, label)
            } catch (e: Exception) {
                Log.e(TAG, "Could not start call recording", e)
                null
            }
            mainHandler.post { onSessionPrepared(prepared) }
        }
    }

    /** Runs on the worker: picks a backend and starts it, or returns null when nothing should be recorded. */
    private fun prepareSession(repository: SettingsRepository, label: String?): Session? {
        val settings = runBlocking { repository.settings.first() }
        // "Unknown numbers only" is not offered any more: Android gives apps no caller number without call-log access
        if (settings.callRecordRule == CallRecordRule.MANUAL) return null
        mainHandler.post { updateNotification(recording = true, label = label) }
        val backend = selectBackend()
        if (backend == null) {
            Log.w(TAG, "Neither the priv-app permission nor Shizuku is available; not recording")
            return null
        }
        val file = try {
            CallOutputFile.create(this, label)
        } catch (e: Exception) {
            Log.e(TAG, "Could not create output file", e)
            return null
        }
        if (!backend.start(file)) {
            file.finish(keep = false)
            return null
        }
        return Session(backend, file)
    }

    private fun onSessionPrepared(prepared: Session?) {
        starting = false
        if (prepared == null) {
            updateNotification(recording = false, label = null)
            return
        }
        if (stopAfterStart || destroyed) {
            stopAfterStart = false
            updateNotification(recording = false, label = null)
            finishSession(prepared)
            return
        }
        session = prepared
    }

    private fun onCallEnded() {
        if (starting) {
            stopAfterStart = true
            return
        }
        stopRecordingIfActive()
    }

    /** Prefers the priv-app path (fully automatic, needs the Magisk module) over Shizuku (needs it running). */
    private fun selectBackend(): CallRecordingBackend? = when {
        checkSelfPermission(android.Manifest.permission.CAPTURE_AUDIO_OUTPUT) == PackageManager.PERMISSION_GRANTED ->
            CallRecordingEngine(this)
        ShizukuAvailability.state() == ShizukuState.READY -> ShizukuCallRecordingEngine(this)
        else -> null
    }

    private fun stopRecordingIfActive() {
        val running = session ?: return
        session = null
        currentNumber = null
        updateNotification(recording = false, label = null)
        finishSession(running)
    }

    /** Stops the backend and publishes the file only if it holds a real recording; an empty one is deleted. */
    private fun finishSession(finished: Session) {
        val work = Runnable {
            val playable = try {
                finished.engine.stop()
            } catch (e: Exception) {
                Log.e(TAG, "Stopping call recording failed", e)
                false
            }
            val uri = finished.output.finish(keep = playable)
            if (uri != null) mainHandler.post { showSaved(uri, finished.engine.oneSided) }
        }
        // The worker is shut down once the service is destroyed, but a late-finishing session must still be closed
        if (destroyed) Thread(work, "call-recorder-stop").start() else worker.execute(work)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.calls_channel_recording), NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun idleNotification(): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_call)
        .setContentTitle(getString(R.string.calls_notification_watching))
        .setOngoing(true)
        .setSilent(true)
        .build()

    private fun updateNotification(recording: Boolean, label: String?) {
        val title = if (recording) getString(R.string.calls_notification_recording) else getString(R.string.calls_notification_watching)
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setContentTitle(title)
            .apply { if (recording && label != null) setContentText(label) }
            .setOngoing(true)
            .setSilent(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
    }

    private fun showSaved(uri: Uri, oneSided: Boolean) {
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "audio/mp4")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setContentTitle(getString(R.string.calls_notification_saved))
            .apply { if (oneSided) setContentText(getString(R.string.calls_notification_saved_one_sided)) }
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, view, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID + 1, notification)
    }

    companion object {
        private const val TAG = "CallRecorderService"
        private const val CHANNEL_ID = "call_recording"
        private const val NOTIFICATION_ID = 101

        fun start(context: Context) {
            // Nothing is recorded in an unpaid copy, so there is nothing to watch for either
            if (!AppAccess.isOpen(context)) return
            val intent = Intent(context, CallRecorderService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
