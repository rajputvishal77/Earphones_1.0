package com.example

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import com.example.audio.EqRepository

/**
 * Android Quick Settings Tile allowing 1-tap system-wide Neckband EQ toggle
 * directly from the Quick Settings shade without opening the app.
 */
class EqQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        EqRepository.init(applicationContext)
        refreshTileVisuals()
    }

    override fun onClick() {
        super.onClick()
        EqRepository.init(applicationContext)

        val currentlyActive = EqRepository.isServiceRunning.value &&
            EqRepository.settings.value.isMasterEnabled

        if (currentlyActive) {
            EqRepository.setMasterEnabled(false)
            AudioService.stop(applicationContext)
            updateTileState(isActive = false)
        } else {
            EqRepository.setMasterEnabled(true)
            try {
                AudioService.start(applicationContext)
                updateTileState(isActive = true)
            } catch (e: Exception) {
                // On strict background launch restrictions, gracefully fall back to inactive state
                Log.w(TAG, "Quick tile could not start AudioService: ${e.message}", e)
                updateTileState(isActive = false)
            }
        }
    }

    private fun refreshTileVisuals() {
        val isActive = EqRepository.isServiceRunning.value &&
            EqRepository.settings.value.isMasterEnabled
        updateTileState(isActive)
    }

    private fun updateTileState(isActive: Boolean) {
        val tile = qsTile ?: return
        val settings = EqRepository.settings.value

        tile.state = if (isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.quick_tile_label)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_eq_notification)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                !isActive -> getString(R.string.quick_tile_subtitle_off)
                settings.z2BoatPresetEnabled -> getString(R.string.quick_tile_subtitle_z2)
                else -> getString(R.string.quick_tile_subtitle_custom)
            }
        }
        tile.updateTile()
    }

    companion object {
        private const val TAG = "EqQuickTileService"

        fun requestTileUpdate(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, EqQuickTileService::class.java),
                )
            }
        }
    }
}
