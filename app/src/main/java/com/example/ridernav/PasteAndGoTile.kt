package com.example.ridernav

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Quick Settings tile: copy an address in any app, pull down the notification shade, tap
 * "Paste & go". RiderNav opens, routes to the copied address and starts navigating.
 */
class PasteAndGoTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = getString(R.string.paste_and_go)
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { openRiderNav() } else openRiderNav()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openRiderNav() {
        val intent = Intent(this, MainActivity::class.java)
            .setAction(ACTION_PASTE_AND_GO)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
