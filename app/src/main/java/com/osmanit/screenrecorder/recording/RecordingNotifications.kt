package com.osmanit.screenrecorder.recording

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.scale
import com.osmanit.screenrecorder.MainActivity
import com.osmanit.screenrecorder.R
import com.osmanit.screenrecorder.editor.EditorActivity
import com.osmanit.screenrecorder.util.Format

class RecordingNotifications(private val context: Context) {

    fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_RECORDING, context.getString(R.string.channel_recording), NotificationManager.IMPORTANCE_LOW)
                    .apply { setShowBadge(false) },
                NotificationChannel(CHANNEL_SAVED, context.getString(R.string.channel_saved), NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { setSound(null, null) },
            )
        )
    }

    fun preparing(): Notification = ongoing().setContentTitle(context.getString(R.string.notification_preparing)).build()

    fun countdown(secondsLeft: Int): Notification = ongoing()
        .setContentTitle(context.getString(R.string.notification_countdown, secondsLeft))
        .addAction(R.drawable.ic_stop, context.getString(R.string.action_cancel), serviceIntent(RecorderService.stopIntent(context), REQUEST_STOP))
        .build()

    fun recording(state: RecorderState.Recording): Notification {
        val builder = ongoing()
        if (state.isPaused) {
            builder.setContentTitle(context.getString(R.string.notification_paused))
                .setContentText(Format.duration(state.elapsedMs(SystemClock.elapsedRealtime())))
                .addAction(R.drawable.ic_play, context.getString(R.string.action_resume), serviceIntent(RecorderService.resumeIntent(context), REQUEST_RESUME))
        } else {
            builder.setContentTitle(context.getString(R.string.notification_recording))
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setWhen(System.currentTimeMillis() - state.elapsedMs(SystemClock.elapsedRealtime()))
                .addAction(R.drawable.ic_pause, context.getString(R.string.action_pause), serviceIntent(RecorderService.pauseIntent(context), REQUEST_PAUSE))
        }
        return builder
            .addAction(R.drawable.ic_stop, context.getString(R.string.action_stop), serviceIntent(RecorderService.stopIntent(context), REQUEST_STOP))
            .build()
    }

    fun saving(): Notification = ongoing().setContentTitle(context.getString(R.string.notification_saving)).setProgress(0, 0, true).build()

    fun update(notification: Notification) = notify(ID_RECORDING, notification)

    fun showSaved(uri: Uri, stoppedForLowStorage: Boolean, stoppedByProjectionRevoked: Boolean = false) {
        val text = when {
            stoppedByProjectionRevoked -> R.string.notification_saved_projection_revoked
            stoppedForLowStorage -> R.string.notification_saved_low_storage
            else -> R.string.notification_saved_text
        }
        val edit = EditorActivity.intent(context, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val notification = resultBuilder(uri, MediaKind.VIDEO)
            .setContentTitle(context.getString(R.string.notification_saved))
            .setContentText(context.getString(text))
            .addAction(R.drawable.ic_edit, context.getString(R.string.action_edit), PendingIntent.getActivity(context, REQUEST_EDIT, edit, PENDING_FLAGS))
            .build()
        notify(ID_RESULT, notification)
    }

    fun showScreenshot(uri: Uri, preview: Bitmap?) {
        val builder = resultBuilder(uri, MediaKind.SCREENSHOT)
            .setContentTitle(context.getString(R.string.notification_screenshot_saved))
            .setContentText(context.getString(R.string.notification_saved_text))
        if (preview != null) {
            // Keep the preview small; large bitmaps can exceed the notification size limit
            val scale = PREVIEW_WIDTH.toFloat() / preview.width
            val small = if (scale < 1f) preview.scale(PREVIEW_WIDTH, (preview.height * scale).toInt()) else preview
            builder.setLargeIcon(small).setStyle(NotificationCompat.BigPictureStyle().bigPicture(small))
        }
        notify(ID_SCREENSHOT, builder.build())
    }

    fun showFailure(reason: FailureReason) {
        val notification = NotificationCompat.Builder(context, CHANNEL_SAVED)
            .setSmallIcon(R.drawable.ic_stat_record)
            .setContentTitle(context.getString(R.string.notification_failed))
            .setContentText(context.getString(failureText(reason)))
            .setAutoCancel(true)
            .setContentIntent(openApp())
            .build()
        notify(ID_RESULT, notification)
    }

    private fun resultBuilder(uri: Uri, kind: MediaKind): NotificationCompat.Builder {
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, kind.mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val share = Intent.createChooser(
            Intent(Intent.ACTION_SEND)
                .setType(kind.mimeType)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            null,
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val offset = if (kind == MediaKind.SCREENSHOT) SCREENSHOT_REQUEST_OFFSET else 0
        return NotificationCompat.Builder(context, CHANNEL_SAVED)
            .setSmallIcon(R.drawable.ic_stat_record)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, REQUEST_VIEW + offset, view, PENDING_FLAGS))
            .addAction(R.drawable.ic_share, context.getString(R.string.action_share), PendingIntent.getActivity(context, REQUEST_SHARE + offset, share, PENDING_FLAGS))
    }

    private fun ongoing() = NotificationCompat.Builder(context, CHANNEL_RECORDING)
        .setSmallIcon(R.drawable.ic_stat_record)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setShowWhen(false)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .setContentIntent(openApp())

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context, REQUEST_OPEN,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PENDING_FLAGS,
    )

    private fun serviceIntent(intent: Intent, requestCode: Int): PendingIntent =
        PendingIntent.getService(context, requestCode, intent, PENDING_FLAGS)

    @SuppressLint("MissingPermission") // checked below; not a runtime permission before Android 13
    private fun notify(id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        NotificationManagerCompat.from(context).notify(id, notification)
    }

    companion object {
        const val ID_RECORDING = 1
        private const val ID_RESULT = 2
        private const val ID_SCREENSHOT = 3
        private const val CHANNEL_RECORDING = "recording"
        private const val CHANNEL_SAVED = "saved"
        private const val PENDING_FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        private const val PREVIEW_WIDTH = 720
        private const val REQUEST_OPEN = 0
        private const val REQUEST_STOP = 1
        private const val REQUEST_PAUSE = 2
        private const val REQUEST_RESUME = 3
        private const val REQUEST_VIEW = 4
        private const val REQUEST_SHARE = 5
        private const val REQUEST_EDIT = 6
        private const val SCREENSHOT_REQUEST_OFFSET = 10

        @StringRes
        fun failureText(reason: FailureReason): Int = when (reason) {
            FailureReason.START_FAILED -> R.string.error_start_failed
            FailureReason.NOTHING_RECORDED -> R.string.error_nothing_recorded
            FailureReason.SCREENSHOT_FAILED -> R.string.error_screenshot_failed
        }
    }
}
