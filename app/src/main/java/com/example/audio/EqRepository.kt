package com.example.audio

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.DolbyModeTileService
import com.example.EqQuickTileService
import com.example.EqToggleWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private val Context.eqDataStore: DataStore<Preferences> by preferencesDataStore(name = "neckband_eq_prefs_v4")

/**
 * Shared process-wide state repository bridging [com.example.AudioService],
 * [DolbyModeTileService], [EqQuickTileService], [EqToggleWidgetProvider], and the Compose UI.
 *
 * Optimizations:
 * - Debounces DataStore disk writes (250 ms) during rapid slider drags while updating
 *   in-memory [StateFlow] immediately for zero-latency DSP response.
 * - Reference-counts a single shared [BluetoothAudioMonitor] instance across UI and service
 *   to avoid duplicate system callbacks and receivers.
 */
object EqRepository {

    private val KEY_MASTER_ENABLED = booleanPreferencesKey("master_enabled_v4")
    private val KEY_DOLBY_MODE = booleanPreferencesKey("dolby_mode_enabled_v4")
    private val KEY_Z2_BOAT_PRESET = booleanPreferencesKey("z2_boat_122_preset_v4")
    private val KEY_PREAMP_DB = floatPreferencesKey("preamp_db_v4")
    private val KEY_BASS_BOOST = booleanPreferencesKey("bass_boost_v4")
    private val KEY_BANDS = List(EqConstants.EQ_BANDS.size) { index ->
        floatPreferencesKey("eq_band_v4_$index")
    }

    private const val PERSIST_DEBOUNCE_MS = 250L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var isInitialized = false

    private var persistJob: Job? = null
    private var btMonitor: BluetoothAudioMonitor? = null
    private var btMonitorRefCount = 0

    private val _settings = MutableStateFlow(EqSettings())
    val settings: StateFlow<EqSettings> = _settings.asStateFlow()

    private val _isServiceRunning = MutableStateFlow(false)
    val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

    private val _dspStatus = MutableStateFlow<DspEngineStatus>(DspEngineStatus.Inactive)
    val dspStatus: StateFlow<DspEngineStatus> = _dspStatus.asStateFlow()

    private val _bluetoothStatus = MutableStateFlow(BluetoothAudioStatus())
    val bluetoothStatus: StateFlow<BluetoothAudioStatus> = _bluetoothStatus.asStateFlow()

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        if (isInitialized) return
        synchronized(this) {
            if (isInitialized) return
            isInitialized = true
            scope.launch {
                val prefs = appCtx.eqDataStore.data.first()
                val dolbyMode = prefs[KEY_DOLBY_MODE] ?: true
                val defaultBands = EqConstants.presetGainsForDolbyMode(dolbyMode)
                val defaultPreAmp = EqConstants.presetPreAmpForDolbyMode(dolbyMode)

                val loadedBands = KEY_BANDS.mapIndexed { index, key ->
                    (prefs[key] ?: defaultBands[index])
                        .coerceIn(EqConstants.MIN_GAIN_DB, EqConstants.MAX_GAIN_DB)
                }
                val loadedPreAmp = (prefs[KEY_PREAMP_DB] ?: defaultPreAmp)
                    .coerceIn(EqConstants.MIN_PREAMP_DB, EqConstants.MAX_PREAMP_DB)

                _settings.value = EqSettings(
                    isMasterEnabled = prefs[KEY_MASTER_ENABLED] ?: true,
                    dolbyModeEnabled = dolbyMode,
                    z2BoatPresetEnabled = prefs[KEY_Z2_BOAT_PRESET] ?: true,
                    bandGains = loadedBands,
                    preAmpGainDb = loadedPreAmp,
                    bassBoostEnabled = prefs[KEY_BASS_BOOST] ?: false,
                )
                notifyExternalToggles()
            }
        }
    }

    fun acquireBluetoothMonitor(context: Context) {
        init(context)
        synchronized(this) {
            btMonitorRefCount++
            if (btMonitor == null) {
                btMonitor = BluetoothAudioMonitor(context.applicationContext) { status ->
                    updateBluetoothStatus(status)
                }.also { it.start() }
            } else {
                btMonitor?.refresh()
            }
        }
    }

    fun releaseBluetoothMonitor() {
        synchronized(this) {
            btMonitorRefCount = (btMonitorRefCount - 1).coerceAtLeast(0)
            if (btMonitorRefCount == 0) {
                btMonitor?.stop()
                btMonitor = null
            }
        }
    }

    fun refreshBluetoothStatus() {
        btMonitor?.refresh()
    }

    fun setMasterEnabled(enabled: Boolean) {
        updateSettings(immediatePersist = true) { it.copy(isMasterEnabled = enabled) }
        notifyExternalToggles()
    }

    /**
     * Switches between Dolby Atmos Mode ON (-2.5 dB Pre-Amp + Dolby-balanced curve + 1.5s Watchdog)
     * and Dolby Atmos Mode OFF (-1.0 dB Pre-Amp + fuller bass-compensated curve + Watchdog paused).
     * Immediately syncs UI sliders, AudioService, and Quick Settings tiles.
     */
    fun setDolbyMode(enabled: Boolean) {
        updateSettings(immediatePersist = true) { current ->
            current.copy(
                dolbyModeEnabled = enabled,
                z2BoatPresetEnabled = true,
                preAmpGainDb = EqConstants.presetPreAmpForDolbyMode(enabled),
                bandGains = EqConstants.presetGainsForDolbyMode(enabled),
            )
        }
        notifyExternalToggles()
    }

    fun setZ2BoatPreset(enabled: Boolean) {
        updateSettings(immediatePersist = true) { current ->
            if (enabled) {
                current.copy(
                    z2BoatPresetEnabled = true,
                    bandGains = EqConstants.presetGainsForDolbyMode(current.dolbyModeEnabled),
                    preAmpGainDb = EqConstants.presetPreAmpForDolbyMode(current.dolbyModeEnabled),
                )
            } else {
                current.copy(
                    z2BoatPresetEnabled = false,
                    bandGains = EqConstants.FLAT_BAND_GAINS,
                    preAmpGainDb = 0.0f,
                )
            }
        }
        notifyExternalToggles()
    }

    fun setBandGain(bandIndex: Int, gainDb: Float) {
        val clamped = gainDb.coerceIn(EqConstants.MIN_GAIN_DB, EqConstants.MAX_GAIN_DB)
        updateSettings(immediatePersist = false) { current ->
            val updated = current.bandGains.toMutableList()
            if (bandIndex in updated.indices) {
                updated[bandIndex] = clamped
            }
            val next = current.copy(bandGains = updated)
            next.copy(z2BoatPresetEnabled = next.matchesZ2BoatCalibration())
        }
    }

    fun setPreAmpGain(gainDb: Float) {
        val clamped = gainDb.coerceIn(EqConstants.MIN_PREAMP_DB, EqConstants.MAX_PREAMP_DB)
        updateSettings(immediatePersist = false) { current ->
            val next = current.copy(preAmpGainDb = clamped)
            next.copy(z2BoatPresetEnabled = next.matchesZ2BoatCalibration())
        }
    }

    fun setBassBoostEnabled(enabled: Boolean) {
        updateSettings(immediatePersist = true) { it.copy(bassBoostEnabled = enabled) }
    }

    fun resetFlat() {
        updateSettings(immediatePersist = true) { current ->
            current.copy(
                z2BoatPresetEnabled = false,
                bandGains = EqConstants.FLAT_BAND_GAINS,
                preAmpGainDb = 0.0f,
            )
        }
        notifyExternalToggles()
    }

    fun updateServiceRunning(running: Boolean) {
        if (_isServiceRunning.value == running) return
        _isServiceRunning.value = running
        notifyExternalToggles()
    }

    fun updateDspStatus(status: DspEngineStatus) {
        _dspStatus.value = status
    }

    fun updateBluetoothStatus(status: BluetoothAudioStatus) {
        if (_bluetoothStatus.value == status) return
        _bluetoothStatus.value = status
        notifyExternalToggles()
    }

    private fun updateSettings(
        immediatePersist: Boolean,
        transform: (EqSettings) -> EqSettings,
    ) {
        _settings.update(transform)
        val snapshot = _settings.value
        val ctx = appContext ?: return

        persistJob?.cancel()
        persistJob = scope.launch {
            if (!immediatePersist) {
                delay(PERSIST_DEBOUNCE_MS)
            }
            ctx.eqDataStore.edit { prefs ->
                prefs[KEY_MASTER_ENABLED] = snapshot.isMasterEnabled
                prefs[KEY_DOLBY_MODE] = snapshot.dolbyModeEnabled
                prefs[KEY_Z2_BOAT_PRESET] = snapshot.z2BoatPresetEnabled
                prefs[KEY_PREAMP_DB] = snapshot.preAmpGainDb
                prefs[KEY_BASS_BOOST] = snapshot.bassBoostEnabled
                snapshot.bandGains.forEachIndexed { idx, value ->
                    prefs[KEY_BANDS[idx]] = value
                }
            }
        }
    }

    private fun notifyExternalToggles() {
        val ctx = appContext ?: return
        EqQuickTileService.requestTileUpdate(ctx)
        DolbyModeTileService.requestTileUpdate(ctx)
        EqToggleWidgetProvider.updateAllWidgets(ctx)
    }
}
