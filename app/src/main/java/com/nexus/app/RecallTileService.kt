package com.nexus.app

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.graphics.drawable.Icon
import android.util.Log

/**
 * Quick Settings tile for toggling Stealth Recall on/off.
 *
 * This is the most reliable trigger method on Android 13+ because it avoids
 * the OS-level key interception that blocks power button events from reaching
 * AccessibilityService. The user just swipes down the notification shade and
 * taps the NEXUS Recall tile.
 *
 * State is tracked via SharedPreferences "recall_state" / "active" so that the
 * tile, NexusAccessibilityService, and StealthRecallService all stay in sync.
 */
class RecallTileService : TileService() {

    companion object {
        private const val TAG = "RecallTile"
        const val PREFS_NAME = "recall_state"
        const val KEY_ACTIVE = "active"
    }

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            label = "NEXUS Recall"
            state = if (isRecallActive()) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            icon = Icon.createWithResource(
                this@RecallTileService,
                android.R.drawable.ic_btn_speak_now
            )
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (isRecallActive()) {
            Log.i(TAG, "Tile tapped — stopping Stealth Recall")
            startService(
                Intent(this, StealthRecallService::class.java).apply {
                    action = StealthRecallService.ACTION_STOP
                }
            )
            setRecallActive(false)
        } else {
            Log.i(TAG, "Tile tapped — starting Stealth Recall")
            startForegroundService(
                Intent(this, StealthRecallService::class.java).apply {
                    action = StealthRecallService.ACTION_START
                }
            )
            setRecallActive(true)
        }
        qsTile?.apply {
            state = if (isRecallActive()) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    private fun isRecallActive(): Boolean =
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .getBoolean(KEY_ACTIVE, false)

    private fun setRecallActive(active: Boolean) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ACTIVE, active)
            .apply()
    }
}
