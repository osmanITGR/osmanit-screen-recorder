package com.osmanit.screenrecorder.recording

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import com.osmanit.screenrecorder.CaptureActivity
import com.osmanit.screenrecorder.R

/** Quick Settings tile: starts a recording from anywhere, or stops the one in progress. */
@RequiresApi(Build.VERSION_CODES.N)
class RecordTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        when (RecorderStateHolder.state.value) {
            RecorderState.Idle -> {
                tile.state = Tile.STATE_INACTIVE
                tile.label = getString(R.string.tile_record)
            }
            // Nothing left to stop while the file is being finished: say so instead of offering a button that does nothing
            RecorderState.Saving -> {
                tile.state = Tile.STATE_UNAVAILABLE
                tile.label = getString(R.string.status_saving)
            }
            else -> {
                tile.state = Tile.STATE_ACTIVE
                tile.label = getString(R.string.tile_stop)
            }
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (RecorderStateHolder.state.value == RecorderState.Idle) {
            launchCollapsed(CaptureActivity.recordIntent(this))
        } else {
            startService(RecorderService.stopIntent(this))
        }
    }
}

/** Quick Settings tile that takes a screenshot, also while recording. */
@RequiresApi(Build.VERSION_CODES.N)
class ScreenshotTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        tile.state = Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_screenshot)
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        launchCollapsed(CaptureActivity.screenshotIntent(this))
    }
}

@RequiresApi(Build.VERSION_CODES.N)
@SuppressLint("StartActivityAndCollapseDeprecated") // the Intent overload only runs below Android 14
private fun TileService.launchCollapsed(intent: Intent) {
    val launch = {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
    if (isLocked) unlockAndRun { launch() } else launch()
}
