package com.example

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.audio.EqRepository

/**
 * Android Quick Settings Tile allowing 1-tap switching between:
 * - Dolby Atmos Mode ON (-2.5 dB Pre-Amp, Dolby-balanced Z2-to-boAt curve, 1.5s Watchdog active)
 * - Dolby Atmos Mode OFF (-1.0 dB Pre-Amp, fuller bass-compensated curve, Watchdog paused)
 * directly from the Quick Settings notification shade without opening the app.
 */
class DolbyModeTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        EqRepository.init(applicationContext)
        updateTileState(EqRepository.settings.value.dolbyModeEnabled)
    }

    override fun onClick() {
        super.onClick()
        EqRepository.init(applicationContext)

        val nextDolbyMode = !EqRepository.settings.value.dolbyModeEnabled
        EqRepository.setDolbyMode(nextDolbyMode)
        updateTileState(nextDolbyMode)

        // Immediately sync AudioService (starts service if master EQ is enabled)
        if (EqRepository.isServiceRunning.value || EqRepository.settings.value.isMasterEnabled) {
            val intent = Intent(applicationContext, AudioService::class.java).apply {
                action = AudioService.ACTION_SET_DOLBY_MODE
                putExtra(AudioService.EXTRA_DOLBY_MODE_ENABLED, nextDolbyMode)
            }
            try {
                if (EqRepository.isServiceRunning.value) {
                    applicationContext.startService(intent)
                } else {
                    ContextCompat.startForegroundService(applicationContext, intent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Dolby tile could not notify AudioService: ${e.message}", e)
            }
        }
    }

    private fun updateTileState(dolbyModeEnabled: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (dolbyModeEnabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.dolby_tile_label)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_eq_notification)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (dolbyModeEnabled) {
                getString(R.string.dolby_tile_subtitle_on)
            } else {
                getString(R.string.dolby_tile_subtitle_off)
            }
        }
        tile.updateTile()
    }

    companion object {
        private const val TAG = "DolbyModeTileService"

        fun requestTileUpdate(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, DolbyModeTileService::class.java),
                )
            }
        }
    }
}
