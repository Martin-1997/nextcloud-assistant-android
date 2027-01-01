package com.zeitlerit.ncassistant.ui.widget

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.zeitlerit.ncassistant.ui.launch.LaunchRequest

/** Quick Settings tile that opens speech-to-text and starts recording. */
class RecordTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        // A button, not a switch: never shown as "on".
        qsTile?.run {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        // On the lock screen: asks to unlock first.
        unlockAndRun(::openRecorder)
    }

    @SuppressLint("StartActivityAndCollapseDeprecated") // the replacement needs API 34
    private fun openRecorder() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, recordIntent(this), PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(recordIntent(this))
        }
    }

    internal companion object {
        fun recordIntent(context: Context): Intent = LaunchRequest.RecordSpeech.toIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
