package io.github.colinkamir.whitenoise

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick Settings toggle, usable from the lock screen shade. */
class NoiseTile : TileService() {

    override fun onStartListening() {
        qsTile?.apply {
            state = if (NoiseService.state == NoiseService.State.ON) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        if (NoiseService.state == NoiseService.State.ON) {
            NoiseService.stop(this)
            return
        }
        try {
            NoiseService.start(this)
        } catch (e: IllegalStateException) {
            // Background start refused: go through an invisible activity shown over the lock screen.
            val intent = Intent(this, StartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34)
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
            else @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
        }
    }
}
