package com.osmanit.screenrecorder.recording

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.service.quicksettings.TileService
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.annotation.WorkerThread
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.LifecycleService
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.settings.AudioSource
import com.osmanit.screenrecorder.settings.RecordingSettings
import com.osmanit.screenrecorder.store.StoreReview
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Owns a capture session: consent token → optional countdown → [RecordingEngine] → saved file, or a single
 * screenshot. State changes happen on the main thread; the engine's blocking start and stop run on one worker so
 * they never overlap. It is a LifecycleService so the facecam can bind the camera to it.
 */
class RecorderService : LifecycleService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var notifications: RecordingNotifications

    private var settings = RecordingSettings()
    private var projection: MediaProjection? = null
    private var engine: RecordingEngine? = null
    private var output: OutputFile? = null
    private var countdownLeft = 0
    private var stopWhenStarted = false
    private var stoppedForLowStorage = false
    private var stoppedByProjectionRevoked = false
    private var capturingScreenshot = false
    private var secureContentWarned = false
    private var micSilenceWarned = false
    private var thermalListener: Any? = null
    private var thermalStatus = 0

    private var screenAwake: ScreenAwake? = null
    private var bubble: FloatingBubble? = null
    private var countdownOverlay: CountdownOverlay? = null
    private var facecam: FacecamOverlay? = null
    private var drawing: DrawingOverlay? = null
    private var watermark: WatermarkOverlay? = null
    private var shakeDetector: ShakeDetector? = null
    private var screenOffReceiverRegistered = false
    private val autoStopRunnable = Runnable { stopRecording() }

    // The time limit counts recorded time only, so it is suspended while paused and resumes with what was left
    private var autoStopRemainingMs = 0L
    private var autoStopArmedAtMs = 0L

    private val state: RecorderState get() = RecorderStateHolder.state.value

    private val projectionCallback = object : MediaProjection.Callback() {
        // The user ended sharing from system UI, or the system revoked it (e.g. leaving the app right after
        // granting consent, or locking the device) - Android 14+ tears down the token silently in these cases
        override fun onStop() {
            if (projection == null) return
            Log.w(TAG, "MediaProjection stopped by the system (state=$state)")
            if (state is RecorderState.Recording || state == RecorderState.Starting) stoppedByProjectionRevoked = true
            stopRecording()
        }
    }

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = stopRecording()
    }

    private val bubbleListener = object : FloatingBubble.Listener {
        override fun onTogglePause() {
            val current = state as? RecorderState.Recording ?: return
            if (current.isPaused) resumeRecording() else pauseRecording()
        }

        override fun onStop() = stopRecording()
        override fun onScreenshot() = captureDuringRecording(CONTROLS_HIDE_MS)
        override fun onToggleDrawing() = toggleDrawing()
        override fun onToggleFacecam() = toggleFacecam()
    }

    private val countdownTick = Runnable { onCountdownTick() }
    private val beginAfterCountdown = Runnable { beginRecording() }

    private val ticker = object : Runnable {
        override fun run() {
            val current = state as? RecorderState.Recording ?: return
            bubble?.update(current.elapsedMs(SystemClock.elapsedRealtime()), current.isPaused)
            mainHandler.postDelayed(this, TICK_MS)
        }
    }

    private val storageCheck = object : Runnable {
        override fun run() {
            if (engine == null) return
            if (OutputFile.availableBytes(this@RecorderService) < LOW_STORAGE_BYTES) {
                stoppedForLowStorage = true
                stopRecording()
            } else {
                mainHandler.postDelayed(this, STORAGE_CHECK_MS)
            }
        }
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        return null
    }

    override fun onCreate() {
        super.onCreate()
        notifications = RecordingNotifications(this)
        notifications.createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> handleStart(intent)
            ACTION_SCREENSHOT -> handleScreenshot(intent)
            ACTION_CAPTURE_FRAME -> captureDuringRecording(intent.getLongExtra(EXTRA_DELAY_MS, CONTROLS_HIDE_MS))
            ACTION_STOP -> stopRecording()
            ACTION_PAUSE -> pauseRecording()
            ACTION_RESUME -> resumeRecording()
            else -> if (state == RecorderState.Idle) stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bubble?.onConfigurationChanged()
        facecam?.onConfigurationChanged()
    }

    override fun onDestroy() {
        // Normally the session is already finished; this covers the system tearing the service down mid-recording
        val runningEngine = engine
        val runningOutput = output
        engine = null
        output = null
        if (runningEngine != null && runningOutput != null) {
            // stop() waits for the encoders to drain, which can take seconds; on the main thread that is an ANR.
            // shutdown() below still lets this queued job finish.
            worker.execute { runningOutput.finish(keep = runCatching { runningEngine.stop() }.getOrDefault(false)) }
        }
        mainHandler.removeCallbacksAndMessages(null)
        stopControls()
        countdownOverlay?.hide()
        projection?.let {
            projection = null
            it.stop()
        }
        if (state != RecorderState.Idle) publish(RecorderState.Idle)
        worker.shutdown()
        super.onDestroy()
    }

    // region Session start

    private fun handleStart(intent: Intent) {
        val busy = state != RecorderState.Idle
        val requested = intent.getBundleExtra(EXTRA_SETTINGS)?.let(RecordingSettings::fromBundle) ?: RecordingSettings()
        // Android requires startForeground() soon after startForegroundService(), and 14+ requires it before getMediaProjection()
        if (!enterForeground(if (busy) currentNotification() else notifications.preparing(), if (busy) settings else requested)) {
            if (!busy) fail(FailureReason.START_FAILED)
            return
        }
        if (busy) return

        settings = requested
        obtainProjection(intent) ?: return fail(FailureReason.START_FAILED)
        if (requested.floatingBubble && Settings.canDrawOverlays(this)) {
            bubble = FloatingBubble(this, bubbleListener, shrinkWhenIdle = requested.bubbleShrinks).also { it.show() }
        }
        if (settings.countdownSeconds > 0) {
            countdownLeft = settings.countdownSeconds
            if (Settings.canDrawOverlays(this)) countdownOverlay = CountdownOverlay(this)
            onCountdownTick()
        } else {
            beginRecording()
        }
    }

    private fun handleScreenshot(intent: Intent) {
        val busy = state != RecorderState.Idle
        if (!enterForeground(if (busy) currentNotification() else notifications.preparing(), if (busy) settings else null)) {
            if (!busy) fail(FailureReason.SCREENSHOT_FAILED)
            return
        }
        if (busy) {
            if (state is RecorderState.Recording) captureDuringRecording(CONTROLS_HIDE_MS)
            return
        }
        val mediaProjection = obtainProjection(intent) ?: return fail(FailureReason.SCREENSHOT_FAILED)
        publish(RecorderState.Starting)
        // Let the consent dialog finish animating away so it isn't in the picture
        mainHandler.postDelayed({ captureStandalone(mediaProjection) }, CONSENT_CLEAR_MS)
    }

    private fun obtainProjection(intent: Intent): MediaProjection? {
        val data = IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java) ?: return null
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val mediaProjection = try {
            getSystemService(MediaProjectionManager::class.java).getMediaProjection(resultCode, data)
        } catch (e: Exception) {
            Log.e(TAG, "getMediaProjection failed", e)
            null
        } ?: return null
        // Must be registered before createVirtualDisplay() on Android 14+
        mediaProjection.registerCallback(projectionCallback, mainHandler)
        projection = mediaProjection
        return mediaProjection
    }

    /** [forSettings] is null for a screenshot, which needs neither microphone nor camera. */
    @SuppressLint("InlinedApi") // ServiceCompat ignores service types on versions that predate them
    private fun enterForeground(notification: Notification, forSettings: RecordingSettings?): Boolean {
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        if (forSettings != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // From Android 11 the mic and camera are cut off in the background unless declared when the service starts
            if (forSettings.audioSource != AudioSource.NONE && isGranted(Manifest.permission.RECORD_AUDIO)) {
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            if (isGranted(Manifest.permission.CAMERA)) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }
        return try {
            ServiceCompat.startForeground(this, RecordingNotifications.ID_RECORDING, notification, type)
            true
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed", e)
            false
        }
    }

    private fun onCountdownTick() {
        if (countdownLeft <= 0) {
            countdownOverlay?.hide()
            countdownOverlay = null
            // Give the overlay a moment to leave the screen so it isn't in the first frames
            mainHandler.postDelayed(beginAfterCountdown, OVERLAY_CLEAR_MS)
            return
        }
        publish(RecorderState.Countdown(countdownLeft))
        notifications.update(notifications.countdown(countdownLeft))
        countdownOverlay?.show(countdownLeft)
        countdownLeft--
        mainHandler.postDelayed(countdownTick, 1000)
    }

    private fun beginRecording() {
        val mediaProjection = projection ?: return
        publish(RecorderState.Starting)
        notifications.update(notifications.preparing())
        val sessionSettings = settings
        worker.execute {
            var file: OutputFile? = null
            try {
                val created = OutputFile.create(this, MediaKind.VIDEO)
                file = created
                val newEngine = RecordingEngine(this, mediaProjection, sessionSettings, created, engineListener)
                newEngine.start()
                mainHandler.post { onRecordingStarted(newEngine, created) }
            } catch (e: Exception) {
                Log.e(TAG, "Could not start recording", e)
                file?.finish(keep = false)
                mainHandler.post { fail(FailureReason.START_FAILED) }
            }
        }
    }

    private fun onRecordingStarted(newEngine: RecordingEngine, file: OutputFile) {
        engine = newEngine
        output = file
        val recording = RecorderState.Recording(startedAtMs = SystemClock.elapsedRealtime())
        publish(recording)
        notifications.update(notifications.recording(recording))

        // A call that was already under way silences the mic before the engine is published, so the specific
        // warning has to be re-checked here; it replaces the generic one, which says much less about the cause.
        if (newEngine.micSilenced) {
            onMicSilencedByCall(newEngine.assistAvailable)
        } else if (newEngine.audioLimited) {
            RecorderStateHolder.emit(RecorderEvent.AudioLimited)
            toast(R.string.toast_audio_limited)
        }
        if (bubble == null && settings.floatingBubble && Settings.canDrawOverlays(this)) {
            bubble = FloatingBubble(this, bubbleListener, shrinkWhenIdle = settings.bubbleShrinks).also { it.show() }
        }
        if (settings.facecamOnStart && Settings.canDrawOverlays(this) && isGranted(Manifest.permission.CAMERA)) {
            toggleFacecam()
        }
        if (settings.watermarkEnabled && settings.watermarkText.isNotBlank() && Settings.canDrawOverlays(this)) {
            watermark = WatermarkOverlay(this, settings).also { it.show() }
        }
        if (settings.maxDurationMinutes > 0) {
            autoStopRemainingMs = settings.maxDurationMinutes * 60 * 1000L
            armAutoStop()
        }
        if (settings.shakeToStop) {
            shakeDetector = ShakeDetector(this) { stopRecording() }.also { it.start() }
        }
        startThermalWatch()
        if (settings.stopOnScreenOff) {
            ContextCompat.registerReceiver(this, screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
            screenOffReceiverRegistered = true
        }
        mainHandler.post(ticker)
        mainHandler.postDelayed(storageCheck, STORAGE_CHECK_MS)

        if (screenAwake == null) screenAwake = ScreenAwake(this).also { it.start() }

        if (stopWhenStarted) stopRecording()
    }

    private val engineListener = object : RecordingEngine.Listener {
        override fun onEngineError(error: Throwable) {
            mainHandler.post { this@RecorderService.onEngineError(error) }
        }

        override fun onSecureContentDetected() {
            mainHandler.post { onSecureContent() }
        }

        override fun onStreamTrouble(gaveUp: Boolean) {
            mainHandler.post { if (engine != null) toast(if (gaveUp) R.string.toast_stream_stopped else R.string.toast_stream_reconnecting) }
        }

        override fun onMicSilenced(assistAvailable: Boolean) {
            mainHandler.post { onMicSilencedByCall(assistAvailable) }
        }

        override fun onAudioSourceLost() {
            mainHandler.post {
                if (engine == null) return@post
                RecorderStateHolder.emit(RecorderEvent.AudioLimited)
                toast(R.string.toast_audio_limited)
            }
        }

        override fun onCallAudioTrialEnded() {
            mainHandler.post {
                if (engine == null) return@post
                // Only the edition that has a trial carries the wording for it
                val message = CallAudioTrial.endedMessage(this@RecorderService) ?: return@post
                Toast.makeText(this@RecorderService, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun onEngineError(error: Throwable) {
        Log.e(TAG, "Engine error, saving what was recorded", error)
        if (engine != null) stopRecording()
    }

    /**
     * Warn once per session that the platform is silencing our microphone - during a call it always does - so a
     * silent recording isn't blamed on the app. Nothing can lift it from here; call audio needs the Calls feature.
     */
    private fun onMicSilencedByCall(assistAvailable: Boolean) {
        if (micSilenceWarned || engine == null) return
        micSilenceWarned = true
        RecorderStateHolder.emit(RecorderEvent.MicSilencedByCall(assistAvailable))
        toast(if (assistAvailable) R.string.toast_enable_in_call_audio else R.string.toast_mic_silenced_by_call)
    }

    /** Warn once per session that the current app blocks recording, so the black stretch isn't a mystery. */
    private fun onSecureContent() {
        if (secureContentWarned || engine == null) return
        secureContentWarned = true
        RecorderStateHolder.emit(RecorderEvent.SecureContentDetected)
        toast(R.string.toast_secure_content)
    }

    // endregion

    // region Controls while recording

    private fun pauseRecording() {
        val current = state as? RecorderState.Recording ?: return
        if (current.isPaused) return
        engine?.pause() ?: return
        val paused = current.pausedAt(SystemClock.elapsedRealtime())
        disarmAutoStop()
        publish(paused)
        notifications.update(notifications.recording(paused))
        bubble?.update(paused.elapsedMs(SystemClock.elapsedRealtime()), true)
    }

    private fun resumeRecording() {
        val current = state as? RecorderState.Recording ?: return
        if (!current.isPaused) return
        engine?.resume() ?: return
        val resumed = current.resumedAt(SystemClock.elapsedRealtime())
        armAutoStop()
        publish(resumed)
        notifications.update(notifications.recording(resumed))
        bubble?.update(resumed.elapsedMs(SystemClock.elapsedRealtime()), false)
    }

    private fun toggleFacecam() {
        facecam?.let {
            it.hide()
            facecam = null
            bubble?.setToolsActive(drawing != null, false)
            return
        }
        if (state !is RecorderState.Recording) return
        if (!Settings.canDrawOverlays(this)) return toast(R.string.toast_overlay_needed)
        if (!isGranted(Manifest.permission.CAMERA)) return toast(R.string.toast_camera_permission)
        facecam = FacecamOverlay(this, this, settings.facecamFrontCamera, settings.facecamShape, settings.facecamBorderColor, settings.gameMode).also {
            it.setHot(ThermalPolicy.slowFacecam(thermalStatus))
            it.show()
        }
        keepBubbleOnTop()
    }

    private fun toggleDrawing() {
        drawing?.let {
            it.hide()
            drawing = null
            bubble?.setToolsActive(false, facecam != null)
            return
        }
        if (state !is RecorderState.Recording) return
        if (!Settings.canDrawOverlays(this)) return toast(R.string.toast_overlay_needed)
        drawing = DrawingOverlay(this) {
            drawing = null
            bubble?.setToolsActive(false, facecam != null)
        }.also { it.show() }
        keepBubbleOnTop()
    }

    /** Overlays stack in the order they are added; re-add the bubble so a new canvas or camera can't cover it. */
    private fun keepBubbleOnTop() {
        val currentBubble = bubble ?: return
        currentBubble.setToolsActive(drawing != null, facecam != null)
        if (currentBubble.isShowing) {
            currentBubble.hide()
            currentBubble.show()
        }
    }

    private fun captureDuringRecording(delayMs: Long) {
        val runningEngine = engine
        if (runningEngine == null || capturingScreenshot) {
            if (state == RecorderState.Idle) stopSelf()
            return
        }
        capturingScreenshot = true
        // Keep our own controls out of the picture; facecam and drawings are part of the content and stay
        val bubbleWasShowing = bubble?.isShowing == true
        bubble?.hide()
        drawing?.setToolbarVisible(false)
        mainHandler.postDelayed({
            runningEngine.captureFrame { bitmap ->
                val uri = bitmap?.let(::saveScreenshot)
                mainHandler.post {
                    capturingScreenshot = false
                    if (bubbleWasShowing && engine === runningEngine) bubble?.show()
                    drawing?.setToolbarVisible(true)
                    onScreenshotResult(uri, bitmap)
                }
            }
        }, delayMs)
    }

    private fun captureStandalone(mediaProjection: MediaProjection) {
        if (projection !== mediaProjection) return
        val metrics = realMetrics()
        var display: VirtualDisplay? = null
        ScreenCapture.grab(
            width = metrics.widthPixels,
            height = metrics.heightPixels,
            attach = { surface ->
                display = mediaProjection.createVirtualDisplay(
                    "Screenshot", metrics.widthPixels, metrics.heightPixels, metrics.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null,
                )
            },
            done = { bitmap ->
                display?.release()
                val uri = bitmap?.let(::saveScreenshot)
                mainHandler.post {
                    onScreenshotResult(uri, bitmap)
                    finishSession()
                }
            },
        )
    }

    @WorkerThread
    private fun saveScreenshot(bitmap: Bitmap): Uri? = try {
        val file = OutputFile.create(this, MediaKind.SCREENSHOT)
        val written = try {
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (e: IOException) {
            Log.e(TAG, "Writing screenshot failed", e)
            false
        }
        file.finish(keep = written)
    } catch (e: Exception) {
        Log.e(TAG, "Saving screenshot failed", e)
        null
    }

    private fun onScreenshotResult(uri: Uri?, bitmap: Bitmap?) {
        if (uri != null) {
            notifications.showScreenshot(uri, bitmap)
            RecorderStateHolder.emit(RecorderEvent.ScreenshotSaved(uri))
            toast(R.string.notification_screenshot_saved)
        } else {
            toast(R.string.error_screenshot_failed)
        }
    }

    // endregion

    // region Session end

    private fun stopRecording() {
        when (state) {
            RecorderState.Idle -> stopSelf()
            is RecorderState.Countdown -> finishSession()
            RecorderState.Starting -> stopWhenStarted = true
            is RecorderState.Recording -> saveRecording()
            RecorderState.Saving -> Unit
        }
    }

    private fun saveRecording() {
        val runningEngine = engine ?: return
        val file = output ?: return
        engine = null
        output = null
        stopControls()
        publish(RecorderState.Saving)
        notifications.update(notifications.saving())
        val lowStorage = stoppedForLowStorage
        val projectionRevoked = stoppedByProjectionRevoked
        worker.execute {
            val playable = try {
                runningEngine.stop()
            } catch (e: Exception) {
                Log.e(TAG, "Stopping engine failed", e)
                false
            }
            val uri = file.finish(keep = playable)
            mainHandler.post {
                if (uri != null) {
                    notifications.showSaved(uri, lowStorage, projectionRevoked)
                    RecorderStateHolder.emit(RecorderEvent.Saved(uri, lowStorage, projectionRevoked))
                    StoreReview.recordingSaved(this@RecorderService)
                } else {
                    notifications.showFailure(FailureReason.NOTHING_RECORDED)
                    RecorderStateHolder.emit(RecorderEvent.Failed(FailureReason.NOTHING_RECORDED))
                }
                finishSession()
            }
        }
    }

    private fun fail(reason: FailureReason) {
        notifications.showFailure(reason)
        RecorderStateHolder.emit(RecorderEvent.Failed(reason))
        toast(RecordingNotifications.failureText(reason))
        finishSession()
    }

    /** Ends the session: tears down controls, releases the consent token and leaves the foreground. */
    private fun finishSession() {
        mainHandler.removeCallbacks(countdownTick)
        mainHandler.removeCallbacks(beginAfterCountdown)
        countdownOverlay?.hide()
        countdownOverlay = null
        stopControls()
        projection?.let {
            projection = null
            it.unregisterCallback(projectionCallback)
            it.stop()
        }
        stopWhenStarted = false
        stoppedForLowStorage = false
        stoppedByProjectionRevoked = false
        secureContentWarned = false
        micSilenceWarned = false
        publish(RecorderState.Idle)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun armAutoStop() {
        if (autoStopRemainingMs <= 0) return
        autoStopArmedAtMs = SystemClock.elapsedRealtime()
        mainHandler.postDelayed(autoStopRunnable, autoStopRemainingMs)
    }

    private fun disarmAutoStop() {
        if (autoStopRemainingMs <= 0) return
        mainHandler.removeCallbacks(autoStopRunnable)
        autoStopRemainingMs = (autoStopRemainingMs - (SystemClock.elapsedRealtime() - autoStopArmedAtMs)).coerceAtLeast(1)
    }

    @SuppressLint("NewApi") // Guarded: thermal status exists from Android 10
    private fun startThermalWatch() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || thermalListener != null) return
        val powerManager = getSystemService(PowerManager::class.java) ?: return
        val listener = PowerManager.OnThermalStatusChangedListener(::onThermalStatus)
        thermalListener = listener
        powerManager.addThermalStatusListener(ContextCompat.getMainExecutor(this), listener)
        onThermalStatus(powerManager.currentThermalStatus)
    }

    @SuppressLint("NewApi")
    private fun stopThermalWatch() {
        val listener = thermalListener as? PowerManager.OnThermalStatusChangedListener ?: return
        thermalListener = null
        getSystemService(PowerManager::class.java)?.removeThermalStatusListener(listener)
    }

    /** A hot phone throttles itself, and the game being recorded stutters first: shed load before it gets there. */
    private fun onThermalStatus(status: Int) {
        thermalStatus = status
        engine?.setHeatScale(ThermalPolicy.liveBitrateScale(status))
        facecam?.setHot(ThermalPolicy.slowFacecam(status))
    }

    private fun stopControls() {
        screenAwake?.stop()
        screenAwake = null
        stopThermalWatch()
        mainHandler.removeCallbacks(autoStopRunnable)
        autoStopRemainingMs = 0
        mainHandler.removeCallbacks(ticker)
        mainHandler.removeCallbacks(storageCheck)
        bubble?.hide()
        bubble = null
        facecam?.hide()
        facecam = null
        drawing?.hide()
        drawing = null
        watermark?.hide()
        watermark = null
        shakeDetector?.stop()
        shakeDetector = null
        if (screenOffReceiverRegistered) {
            unregisterReceiver(screenOffReceiver)
            screenOffReceiverRegistered = false
        }
    }

    // endregion

    private fun currentNotification(): Notification = when (val current = state) {
        is RecorderState.Countdown -> notifications.countdown(current.secondsLeft)
        is RecorderState.Recording -> notifications.recording(current)
        RecorderState.Saving -> notifications.saving()
        RecorderState.Idle, RecorderState.Starting -> notifications.preparing()
    }

    private fun publish(newState: RecorderState) {
        RecorderStateHolder.set(newState)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        for (tile in listOf(RecordTileService::class.java, ScreenshotTileService::class.java)) {
            try {
                TileService.requestListeningState(this, ComponentName(this, tile))
            } catch (e: Exception) {
                Log.w(TAG, "Tile refresh failed", e)
            }
        }
    }

    private fun realMetrics(): DisplayMetrics {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(metrics)
        return metrics
    }

    private fun isGranted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun toast(@StringRes message: Int) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    companion object {
        private const val TAG = "RecorderService"
        private const val ACTION_START = "com.osmanit.screenrecorder.action.START"
        private const val ACTION_SCREENSHOT = "com.osmanit.screenrecorder.action.SCREENSHOT"
        private const val ACTION_CAPTURE_FRAME = "com.osmanit.screenrecorder.action.CAPTURE_FRAME"
        private const val ACTION_STOP = "com.osmanit.screenrecorder.action.STOP"
        private const val ACTION_PAUSE = "com.osmanit.screenrecorder.action.PAUSE"
        private const val ACTION_RESUME = "com.osmanit.screenrecorder.action.RESUME"
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_RESULT_DATA = "result_data"
        private const val EXTRA_SETTINGS = "settings"
        private const val EXTRA_DELAY_MS = "delay_ms"
        private const val TICK_MS = 500L
        private const val STORAGE_CHECK_MS = 5_000L
        private const val LOW_STORAGE_BYTES = 150L * 1024 * 1024
        private const val OVERLAY_CLEAR_MS = 250L
        private const val CONSENT_CLEAR_MS = 700L
        private const val CONTROLS_HIDE_MS = 200L

        fun startIntent(context: Context, resultCode: Int, data: Intent, settings: RecordingSettings): Intent =
            Intent(context, RecorderService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, data)
                .putExtra(EXTRA_SETTINGS, settings.toBundle())

        fun screenshotIntent(context: Context, resultCode: Int, data: Intent): Intent =
            Intent(context, RecorderService::class.java)
                .setAction(ACTION_SCREENSHOT)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, data)

        /** Screenshot while recording; [delayMs] leaves time for panels like Quick Settings to close. */
        fun captureFrameIntent(context: Context, delayMs: Long = CONTROLS_HIDE_MS): Intent =
            Intent(context, RecorderService::class.java).setAction(ACTION_CAPTURE_FRAME).putExtra(EXTRA_DELAY_MS, delayMs)

        fun stopIntent(context: Context): Intent = Intent(context, RecorderService::class.java).setAction(ACTION_STOP)

        fun pauseIntent(context: Context): Intent = Intent(context, RecorderService::class.java).setAction(ACTION_PAUSE)

        fun resumeIntent(context: Context): Intent = Intent(context, RecorderService::class.java).setAction(ACTION_RESUME)
    }
}
