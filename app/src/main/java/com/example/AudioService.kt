package com.example

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.audio.DspEngineStatus
import com.example.audio.EqConstants
import com.example.audio.EqRepository
import com.example.audio.EqSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Manifest-registered receiver for [AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION] and
 * [AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION] emitted by media players
 * (Spotify, Poweramp, local players, etc.).
 *
 * Forwards dedicated per-app session IDs (> 0) to [AudioService] while [AudioService] also
 * maintains a Global Session 0 fallback + Dolby-aware 1.5-second watchdog for players like
 * YouTube, Chrome, and games that do not broadcast an audio session ID on non-root devices.
 */
class AudioSessionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val sessionId = intent.getIntExtra(
            AudioEffect.EXTRA_AUDIO_SESSION,
            AudioEffect.ERROR_BAD_VALUE,
        )
        if (sessionId <= 0) return

        val packageName = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
        if (packageName == context.packageName) return

        when (action) {
            AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
                EqRepository.init(context)
                if (EqRepository.isServiceRunning.value) {
                    val attachIntent = Intent(context, AudioService::class.java).apply {
                        this.action = AudioService.ACTION_ATTACH_SESSION
                        putExtra(AudioService.EXTRA_SESSION_ID, sessionId)
                        putExtra(AudioService.EXTRA_SESSION_PACKAGE, packageName)
                    }
                    runCatching { context.startService(attachIntent) }
                }
            }

            AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> {
                if (EqRepository.isServiceRunning.value) {
                    val detachIntent = Intent(context, AudioService::class.java).apply {
                        this.action = AudioService.ACTION_DETACH_SESSION
                        putExtra(AudioService.EXTRA_SESSION_ID, sessionId)
                    }
                    runCatching { context.startService(detachIntent) }
                }
            }
        }
    }
}

/**
 * Hybrid Session + Dolby-Aware 1.5-Second Watchdog Foreground Service:
 *
 * 1. Dedicated Per-App Sessions (`sessionId > 0`):
 *    Listens for [AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION] and
 *    [AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION] so players like Spotify receive
 *    dedicated [DynamicsProcessing] instances stored in [activeDynamicsSessions].
 * 2. Global Session 0 Fallback (`audioSessionId = 0`):
 *    Always maintains a fallback `DynamicsProcessing(Int.MAX_VALUE, 0, config)` instance so
 *    YouTube, Chrome, and games still get equalized when they do not broadcast a session ID.
 * 3. Dolby Atmos Mode & Battery-Aware Watchdog:
 *    - Dolby Mode ON (Default): -2.5 dB Pre-Amp + Dolby-balanced Z2-to-boAt 122 ANC curve +
 *      1.5-second watchdog loop active to reclaim control if Dolby Atmos overrides DynamicsProcessing.
 *    - Dolby Mode OFF: -1.0 dB Pre-Amp + fuller bass-compensated curve + watchdog paused to save battery.
 * 4. Live Status Telemetry:
 *    Exposes [dspStatusText] (`StateFlow<String>`) showing active session count, Dolby/Watchdog
 *    state, and live `hasControl()` status for on-screen verification.
 */
class AudioService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val dspLock = Any()

    // Global Session 0 fallback DSP (covers YouTube, Chrome, games, system audio)
    private var globalDynamics: DynamicsProcessing? = null
    private var globalLegacyEqualizer: Equalizer? = null

    // Dedicated per-app session maps (keys are strictly > 0 from OPEN_AUDIO_EFFECT_CONTROL_SESSION)
    private val activeDynamicsSessions = ConcurrentHashMap<Int, DynamicsProcessing>()
    private val activeLegacySessions = ConcurrentHashMap<Int, Equalizer>()
    private val sessionPackages = ConcurrentHashMap<Int, String>()

    private var watchdogJob: Job? = null
    private val watchdogReclaimCount = AtomicInteger(0)

    private var lastAppliedSettings: EqSettings? = null
    private var lastNotificationKey: String? = null
    private var lastBluetoothConnected: Boolean = false

    private val sessionBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val sessionId = intent.getIntExtra(
                AudioEffect.EXTRA_AUDIO_SESSION,
                AudioEffect.ERROR_BAD_VALUE,
            )
            if (sessionId <= 0) return

            val pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
            if (pkg == packageName) return

            when (action) {
                AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
                    attachToAppSession(sessionId, pkg)
                }

                AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> {
                    detachFromAppSession(sessionId)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        EqRepository.acquireBluetoothMonitor(applicationContext)
        createNotificationChannel()
        EqRepository.updateServiceRunning(true)

        registerAudioSessionReceiver()
        ensureGlobalFallbackSession(forceRecreate = false)
        syncWatchdogForDolbyMode(EqRepository.settings.value.dolbyModeEnabled)
        publishDspStatus()
        observeStateUpdates()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_TOGGLE_MASTER -> {
                val next = !EqRepository.settings.value.isMasterEnabled
                EqRepository.setMasterEnabled(next)
            }

            ACTION_SET_DOLBY_MODE -> {
                val enabled = intent.getBooleanExtra(
                    EXTRA_DOLBY_MODE_ENABLED,
                    !EqRepository.settings.value.dolbyModeEnabled,
                )
                if (EqRepository.settings.value.dolbyModeEnabled != enabled) {
                    EqRepository.setDolbyMode(enabled)
                }
            }

            ACTION_TOGGLE_PRESET -> {
                val current = EqRepository.settings.value.z2BoatPresetEnabled
                EqRepository.setZ2BoatPreset(!current)
            }

            ACTION_ATTACH_SESSION -> {
                val sessionId = intent.getIntExtra(EXTRA_SESSION_ID, AudioEffect.ERROR_BAD_VALUE)
                val pkg = intent.getStringExtra(EXTRA_SESSION_PACKAGE)
                if (sessionId > 0) attachToAppSession(sessionId, pkg)
            }

            ACTION_DETACH_SESSION -> {
                val sessionId = intent.getIntExtra(EXTRA_SESSION_ID, AudioEffect.ERROR_BAD_VALUE)
                if (sessionId > 0) detachFromAppSession(sessionId)
            }
        }

        // Ensure Global Session 0 fallback is always alive while service is running
        ensureGlobalFallbackSession(forceRecreate = false)

        val currentSettings = EqRepository.settings.value
        syncWatchdogForDolbyMode(currentSettings.dolbyModeEnabled)

        val btStatus = EqRepository.bluetoothStatus.value
        val notification = buildNotification(
            settings = currentSettings,
            btConnected = btStatus.isConnected,
            btDeviceName = btStatus.deviceName,
        )

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }

        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            lastNotificationKey = computeNotificationKey(
                currentSettings,
                btStatus.isConnected,
                btStatus.deviceName,
            )
        } catch (e: Exception) {
            Log.e(TAG, "Unable to promote AudioService to foreground: ${e.message}", e)
        }

        applySettingsToAllSessions(currentSettings, forceAll = lastAppliedSettings == null)
        publishDspStatus()

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        pauseWatchdogLoop()
        unregisterAudioSessionReceiver()
        releaseAllSessions()
        EqRepository.releaseBluetoothMonitor()
        EqRepository.updateServiceRunning(false)
        EqRepository.updateDspStatus(DspEngineStatus.Inactive)
        _dspStatusText.value = STATUS_STOPPED
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun registerAudioSessionReceiver() {
        val sessionFilter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        ContextCompat.registerReceiver(
            this,
            sessionBroadcastReceiver,
            sessionFilter,
            ContextCompat.RECEIVER_EXPORTED,
        )
    }

    private fun unregisterAudioSessionReceiver() {
        runCatching { unregisterReceiver(sessionBroadcastReceiver) }
    }

    /**
     * Runs the 1.5-second watchdog coroutine only when Dolby Atmos Mode is ON.
     * Pauses the watchdog loop when Dolby Atmos Mode is OFF to conserve battery.
     */
    private fun syncWatchdogForDolbyMode(dolbyModeEnabled: Boolean) {
        if (dolbyModeEnabled) {
            if (watchdogJob?.isActive != true) {
                startWatchdogLoop()
            }
        } else {
            pauseWatchdogLoop()
        }
    }

    private fun startWatchdogLoop() {
        watchdogJob?.cancel()
        watchdogJob = serviceScope.launch {
            Log.i(TAG, "Started 1.5-second Dolby Atmos Watchdog loop")
            while (isActive) {
                delay(WATCHDOG_INTERVAL_MS)
                runWatchdogCheck()
            }
        }
    }

    private fun pauseWatchdogLoop() {
        if (watchdogJob != null) {
            watchdogJob?.cancel()
            watchdogJob = null
            Log.i(TAG, "Paused 1.5-second Watchdog loop (Dolby Mode OFF — battery saver)")
        }
    }

    private fun runWatchdogCheck() {
        val settings = EqRepository.settings.value
        if (!settings.dolbyModeEnabled) return

        var reclaimedAny = false

        synchronized(dspLock) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                // 1. Check Global Session 0 fallback
                val globalDp = globalDynamics
                val globalHealthy = if (globalDp == null) {
                    false
                } else {
                    val hasControl = runCatching { globalDp.hasControl() }.getOrDefault(false)
                    val isEnabled = runCatching { globalDp.enabled }.getOrDefault(false)
                    hasControl && (!settings.isMasterEnabled || isEnabled)
                }

                if (!globalHealthy) {
                    Log.w(
                        TAG,
                        "Watchdog reclaiming Global Session 0 (dp=${globalDp != null}, " +
                            "masterEnabled=${settings.isMasterEnabled})",
                    )
                    recreateGlobalSessionLocked(settings)
                    reclaimedAny = true
                }

                // 2. Check dedicated per-app sessions (Spotify, etc.)
                val sessionIds = activeDynamicsSessions.keys.toList()
                for (sessionId in sessionIds) {
                    val dp = activeDynamicsSessions[sessionId] ?: continue
                    val hasControl = runCatching { dp.hasControl() }.getOrDefault(false)
                    val isEnabled = runCatching { dp.enabled }.getOrDefault(false)
                    val healthy = hasControl && (!settings.isMasterEnabled || isEnabled)

                    if (!healthy) {
                        Log.w(
                            TAG,
                            "Watchdog reclaiming per-app session $sessionId " +
                                "(hasControl=$hasControl, enabled=$isEnabled)",
                        )
                        val recreated = recreateAppSessionLocked(sessionId, settings)
                        if (recreated) {
                            reclaimedAny = true
                        }
                    }
                }
            } else {
                // Legacy API < 28 fallback watchdog
                val eq = globalLegacyEqualizer
                val healthy = eq != null &&
                    runCatching { eq.hasControl() }.getOrDefault(false) &&
                    (!settings.isMasterEnabled || runCatching { eq.enabled }.getOrDefault(false))
                if (!healthy) {
                    recreateGlobalSessionLocked(settings)
                    reclaimedAny = true
                }
            }
        }

        if (reclaimedAny) {
            watchdogReclaimCount.incrementAndGet()
        }

        publishDspStatus()
        val bt = EqRepository.bluetoothStatus.value
        updateNotificationIfChanged(settings, bt.isConnected, bt.deviceName)
    }

    private fun ensureGlobalFallbackSession(forceRecreate: Boolean) {
        val settings = EqRepository.settings.value
        synchronized(dspLock) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                if (forceRecreate || globalDynamics == null) {
                    recreateGlobalSessionLocked(settings)
                }
            } else {
                if (forceRecreate || globalLegacyEqualizer == null) {
                    recreateGlobalSessionLocked(settings)
                }
            }
        }
    }

    private fun recreateGlobalSessionLocked(settings: EqSettings) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            globalDynamics?.let { old ->
                runCatching {
                    old.enabled = false
                    old.release()
                }
            }
            globalDynamics = null

            try {
                val dp = createConfiguredDynamicsProcessing(GLOBAL_SESSION_ID)
                globalDynamics = dp
                applySettingsToDynamicsSession(
                    dp = dp,
                    settings = settings,
                    previous = null,
                    forceAll = true,
                )
                Log.i(
                    TAG,
                    "Global Session 0 DynamicsProcessing active (hasControl=${dp.hasControl()}, " +
                        "enabled=${dp.enabled})",
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create Global Session 0 DynamicsProcessing: ${e.message}", e)
            }
        } else {
            globalLegacyEqualizer?.let { old ->
                runCatching {
                    old.enabled = false
                    old.release()
                }
            }
            globalLegacyEqualizer = null

            try {
                val eq = Equalizer(DSP_PRIORITY, GLOBAL_SESSION_ID)
                globalLegacyEqualizer = eq
                applySettingsToLegacySession(eq, settings)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create Global Session 0 Equalizer: ${e.message}", e)
            }
        }
    }

    private fun attachToAppSession(sessionId: Int, pkg: String?) {
        if (sessionId <= 0) return

        if (!pkg.isNullOrBlank()) {
            sessionPackages[sessionId] = pkg
        }

        val settings = EqRepository.settings.value
        synchronized(dspLock) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val existing = activeDynamicsSessions[sessionId]
                val existingHealthy = existing != null &&
                    runCatching { existing.hasControl() }.getOrDefault(false)

                if (existing != null && existingHealthy) {
                    applySettingsToDynamicsSession(
                        dp = existing,
                        settings = settings,
                        previous = null,
                        forceAll = true,
                    )
                } else {
                    recreateAppSessionLocked(sessionId, settings)
                }
            } else {
                if (!activeLegacySessions.containsKey(sessionId)) {
                    try {
                        val eq = Equalizer(DSP_PRIORITY, sessionId)
                        activeLegacySessions[sessionId] = eq
                        applySettingsToLegacySession(eq, settings)
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to attach legacy Equalizer to session $sessionId: ${e.message}")
                    }
                }
            }
        }

        publishDspStatus()
        val bt = EqRepository.bluetoothStatus.value
        updateNotificationIfChanged(settings, bt.isConnected, bt.deviceName)
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun recreateAppSessionLocked(sessionId: Int, settings: EqSettings): Boolean {
        activeDynamicsSessions.remove(sessionId)?.let { old ->
            runCatching {
                old.enabled = false
                old.release()
            }
        }

        return try {
            val dp = createConfiguredDynamicsProcessing(sessionId)
            activeDynamicsSessions[sessionId] = dp
            applySettingsToDynamicsSession(
                dp = dp,
                settings = settings,
                previous = null,
                forceAll = true,
            )
            Log.i(
                TAG,
                "Attached DynamicsProcessing to app session $sessionId " +
                    "(${sessionPackages[sessionId] ?: "unknown"}, hasControl=${dp.hasControl()})",
            )
            true
        } catch (e: Exception) {
            sessionPackages.remove(sessionId)
            Log.w(TAG, "Pruned closed/unavailable app session $sessionId: ${e.message}")
            false
        }
    }

    private fun detachFromAppSession(sessionId: Int) {
        if (sessionId <= 0) return

        synchronized(dspLock) {
            sessionPackages.remove(sessionId)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                activeDynamicsSessions.remove(sessionId)?.let { dp ->
                    runCatching {
                        dp.enabled = false
                        dp.release()
                    }
                    Log.i(TAG, "Released DynamicsProcessing for closed app session $sessionId")
                }
            } else {
                activeLegacySessions.remove(sessionId)?.let { eq ->
                    runCatching {
                        eq.enabled = false
                        eq.release()
                    }
                }
            }
        }

        publishDspStatus()
        val bt = EqRepository.bluetoothStatus.value
        updateNotificationIfChanged(EqRepository.settings.value, bt.isConnected, bt.deviceName)
    }

    private fun releaseAllSessions() {
        synchronized(dspLock) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                globalDynamics?.let { dp ->
                    runCatching {
                        dp.enabled = false
                        dp.release()
                    }
                }
                globalDynamics = null

                activeDynamicsSessions.keys.toList().forEach { id ->
                    activeDynamicsSessions.remove(id)?.let { dp ->
                        runCatching {
                            dp.enabled = false
                            dp.release()
                        }
                    }
                }
            }

            globalLegacyEqualizer?.let { eq ->
                runCatching {
                    eq.enabled = false
                    eq.release()
                }
            }
            globalLegacyEqualizer = null

            activeLegacySessions.keys.toList().forEach { id ->
                activeLegacySessions.remove(id)?.let { eq ->
                    runCatching {
                        eq.enabled = false
                        eq.release()
                    }
                }
            }

            sessionPackages.clear()
            lastAppliedSettings = null
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun createConfiguredDynamicsProcessing(sessionId: Int): DynamicsProcessing {
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            CHANNEL_COUNT,
            true,
            EqConstants.BASS_BOOST_PRE_EQ_CUTOFFS_HZ.size,
            false,
            0,
            true,
            EqConstants.EQ_BANDS.size,
            true,
        ).build()

        // Create with Int.MAX_VALUE priority so our EQ wins over Dolby Atmos / OEM effects
        val dp = DynamicsProcessing(DSP_PRIORITY, sessionId, config)

        // Immediately reflect control-loss events in UI status
        dp.setControlStatusListener { _, controlGranted ->
            if (!controlGranted) {
                Log.w(TAG, "Control lost on session $sessionId")
            }
            publishDspStatus()
        }

        // Enable Limiter stage at -1.0 dB threshold to protect 13mm boAt drivers from clipping
        val limiter = DynamicsProcessing.Limiter(
            true,
            true,
            0,
            1.0f,
            60.0f,
            10.0f,
            EqConstants.LIMITER_THRESHOLD_DB,
            0.0f,
        )
        dp.setLimiterAllChannelsTo(limiter)

        return dp
    }

    private fun observeStateUpdates() {
        serviceScope.launch {
            combine(
                EqRepository.settings,
                EqRepository.bluetoothStatus,
            ) { settings, btStatus ->
                settings to btStatus
            }.collect { (settings, btStatus) ->
                val btJustConnected = btStatus.isConnected && !lastBluetoothConnected
                lastBluetoothConnected = btStatus.isConnected

                syncWatchdogForDolbyMode(settings.dolbyModeEnabled)
                applySettingsToAllSessions(settings, forceAll = btJustConnected)
                publishDspStatus()
                updateNotificationIfChanged(settings, btStatus.isConnected, btStatus.deviceName)
            }
        }
    }

    private fun applySettingsToAllSessions(settings: EqSettings, forceAll: Boolean) {
        synchronized(dspLock) {
            val previous = lastAppliedSettings
            if (!forceAll && previous == settings) return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                // 1. Apply to Global Session 0 fallback
                val globalDp = globalDynamics
                if (globalDp == null) {
                    recreateGlobalSessionLocked(settings)
                } else {
                    val ok = applySettingsToDynamicsSession(globalDp, settings, previous, forceAll)
                    if (!ok) {
                        recreateGlobalSessionLocked(settings)
                    }
                }

                // 2. Apply to all dedicated per-app sessions
                val deadSessionIds = mutableListOf<Int>()
                activeDynamicsSessions.forEach { (sessionId, dp) ->
                    val ok = applySettingsToDynamicsSession(dp, settings, previous, forceAll)
                    if (!ok) deadSessionIds.add(sessionId)
                }
                deadSessionIds.forEach { id ->
                    sessionPackages.remove(id)
                    activeDynamicsSessions.remove(id)?.let { stale ->
                        runCatching {
                            stale.enabled = false
                            stale.release()
                        }
                    }
                }
            } else {
                val globalEq = globalLegacyEqualizer
                if (globalEq == null || !applySettingsToLegacySession(globalEq, settings)) {
                    recreateGlobalSessionLocked(settings)
                }

                val deadSessionIds = mutableListOf<Int>()
                activeLegacySessions.forEach { (sessionId, eq) ->
                    val ok = applySettingsToLegacySession(eq, settings)
                    if (!ok) deadSessionIds.add(sessionId)
                }
                deadSessionIds.forEach { id ->
                    sessionPackages.remove(id)
                    activeLegacySessions.remove(id)?.let { stale ->
                        runCatching {
                            stale.enabled = false
                            stale.release()
                        }
                    }
                }
            }

            lastAppliedSettings = settings
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun applySettingsToDynamicsSession(
        dp: DynamicsProcessing,
        settings: EqSettings,
        previous: EqSettings?,
        forceAll: Boolean,
    ): Boolean {
        return try {
            if (forceAll || previous?.isMasterEnabled != settings.isMasterEnabled) {
                dp.enabled = settings.isMasterEnabled
            }
            if (!settings.isMasterEnabled) return true

            val reEnabled = previous?.isMasterEnabled == false

            // 1. Pre-Amp gain (-2.5 dB when Dolby Mode ON, -1.0 dB when Dolby Mode OFF)
            if (forceAll || reEnabled || previous?.preAmpGainDb != settings.preAmpGainDb) {
                dp.setInputGainAllChannelsTo(settings.preAmpGainDb)
            }

            // 2. Pre-EQ: Optional Bass Boost low-shelf
            if (forceAll || reEnabled || previous?.bassBoostEnabled != settings.bassBoostEnabled) {
                val bassPreEqGains = settings.computeBassBoostPreEqGains()
                val preEq = DynamicsProcessing.Eq(
                    true,
                    settings.bassBoostEnabled,
                    EqConstants.BASS_BOOST_PRE_EQ_CUTOFFS_HZ.size,
                )
                EqConstants.BASS_BOOST_PRE_EQ_CUTOFFS_HZ.forEachIndexed { index, cutoffHz ->
                    preEq.setBand(
                        index,
                        DynamicsProcessing.EqBand(true, cutoffHz, bassPreEqGains[index]),
                    )
                }
                dp.setPreEqAllChannelsTo(preEq)
            }

            // 3. Post-EQ: Exact 10-band curve (31 Hz to 16 kHz)
            if (forceAll || reEnabled || previous?.bandGains != settings.bandGains) {
                val postEq = DynamicsProcessing.Eq(
                    true,
                    true,
                    EqConstants.EQ_BANDS.size,
                )
                EqConstants.EQ_BANDS.forEachIndexed { index, spec ->
                    val gainDb = settings.bandGains.getOrElse(index) { 0f }
                    postEq.setBand(
                        index,
                        DynamicsProcessing.EqBand(true, spec.cutoffHz, gainDb),
                    )
                }
                dp.setPostEqAllChannelsTo(postEq)
            }

            true
        } catch (e: Exception) {
            Log.w(TAG, "Error applying settings to DynamicsProcessing session: ${e.message}")
            false
        }
    }

    private fun applySettingsToLegacySession(eq: Equalizer, settings: EqSettings): Boolean {
        return try {
            eq.enabled = settings.isMasterEnabled
            if (!settings.isMasterEnabled) return true
            val numBands = eq.numberOfBands.toInt()
            val minLevel = eq.bandLevelRange[0].toInt()
            val maxLevel = eq.bandLevelRange[1].toInt()
            for (band in 0 until numBands) {
                val centerHz = eq.getCenterFreq(band.toShort()) / 1000f
                val gainDb = settings.evaluateResponseAtHz(centerHz)
                val millibels = (gainDb * 100f).toInt().coerceIn(minLevel, maxLevel).toShort()
                eq.setBandLevel(band.toShort(), millibels)
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    private data class DspHealthSnapshot(
        val globalActive: Boolean,
        val appSessionCount: Int,
        val totalSessions: Int,
        val hasControl: Boolean,
        val anyEnabled: Boolean,
        val activeAppLabel: String?,
        val reclaims: Int,
    )

    private fun captureHealthSnapshot(): DspHealthSnapshot {
        return synchronized(dspLock) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val globalDp = globalDynamics
                val globalActive = globalDp != null
                val globalControl = globalDp?.let { runCatching { it.hasControl() }.getOrDefault(false) } ?: false
                val globalEnabled = globalDp?.let { runCatching { it.enabled }.getOrDefault(false) } ?: false

                val appCount = activeDynamicsSessions.size
                val appControl = activeDynamicsSessions.values.any { dp ->
                    runCatching { dp.hasControl() }.getOrDefault(false)
                }
                val appEnabled = activeDynamicsSessions.values.any { dp ->
                    runCatching { dp.enabled }.getOrDefault(false)
                }

                DspHealthSnapshot(
                    globalActive = globalActive,
                    appSessionCount = appCount,
                    totalSessions = (if (globalActive) 1 else 0) + appCount,
                    hasControl = globalControl || appControl,
                    anyEnabled = globalEnabled || appEnabled,
                    activeAppLabel = resolveActiveAppLabel(),
                    reclaims = watchdogReclaimCount.get(),
                )
            } else {
                val globalEq = globalLegacyEqualizer
                val globalActive = globalEq != null
                val globalControl = globalEq?.let { runCatching { it.hasControl() }.getOrDefault(false) } ?: false
                val globalEnabled = globalEq?.let { runCatching { it.enabled }.getOrDefault(false) } ?: false
                val appCount = activeLegacySessions.size

                DspHealthSnapshot(
                    globalActive = globalActive,
                    appSessionCount = appCount,
                    totalSessions = (if (globalActive) 1 else 0) + appCount,
                    hasControl = globalControl || activeLegacySessions.values.any {
                        runCatching { it.hasControl() }.getOrDefault(false)
                    },
                    anyEnabled = globalEnabled || activeLegacySessions.values.any {
                        runCatching { it.enabled }.getOrDefault(false)
                    },
                    activeAppLabel = resolveActiveAppLabel(),
                    reclaims = watchdogReclaimCount.get(),
                )
            }
        }
    }

    private fun resolveActiveAppLabel(): String? {
        val pkg = sessionPackages.values.firstOrNull() ?: return null
        return runCatching {
            val appInfo = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        }.getOrElse {
            pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }

    private fun publishDspStatus() {
        val settings = EqRepository.settings.value
        val snap = captureHealthSnapshot()

        val scopeSummary = buildString {
            if (snap.globalActive && snap.appSessionCount > 0) {
                val appLabel = snap.activeAppLabel ?: "${snap.appSessionCount} app"
                append("Global 0 + ${snap.appSessionCount} app: $appLabel")
            } else if (snap.globalActive) {
                append("Global 0")
            } else if (snap.appSessionCount > 0) {
                append("${snap.appSessionCount} app")
            } else {
                append("None")
            }
        }

        val dolbyLabel = if (settings.dolbyModeEnabled) {
            "Dolby ON (Watchdog)"
        } else {
            "Dolby OFF (Watchdog Paused)"
        }

        val statusLine = buildString {
            when {
                snap.totalSessions == 0 -> append("Init Failed")
                !settings.isMasterEnabled -> append("Bypassed")
                snap.hasControl && snap.anyEnabled -> append("Active")
                !snap.hasControl -> append("Reclaiming (Dolby)")
                else -> append("Enabling")
            }
            append(" • $dolbyLabel")
            append(" • Sessions: ${snap.totalSessions} ($scopeSummary)")
            append(" • hasControl: ${snap.hasControl}")
            if (settings.dolbyModeEnabled && snap.reclaims > 0) {
                append(" • Reclaims: ${snap.reclaims}")
            }
        }

        _dspStatusText.value = statusLine

        if (snap.totalSessions > 0) {
            val label = when {
                snap.activeAppLabel != null -> "Global 0 + ${snap.activeAppLabel}"
                snap.globalActive -> "Global 0"
                else -> null
            }
            EqRepository.updateDspStatus(
                DspEngineStatus.Active(
                    engineName = if (settings.dolbyModeEnabled) "Dolby ON DSP" else "Dolby OFF DSP",
                    activeSessionCount = snap.totalSessions,
                    activeAppLabel = label,
                ),
            )
        } else {
            EqRepository.updateDspStatus(DspEngineStatus.Listening)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun computeNotificationKey(
        settings: EqSettings,
        btConnected: Boolean,
        btDeviceName: String?,
    ): String {
        val snap = captureHealthSnapshot()
        return "${settings.isMasterEnabled}|${settings.dolbyModeEnabled}|" +
            "${settings.z2BoatPresetEnabled}|${snap.totalSessions}|${snap.hasControl}|" +
            "${snap.activeAppLabel.orEmpty()}|$btConnected|${btDeviceName.orEmpty()}"
    }

    private fun updateNotificationIfChanged(
        settings: EqSettings,
        btConnected: Boolean,
        btDeviceName: String?,
    ) {
        val nextKey = computeNotificationKey(settings, btConnected, btDeviceName)
        if (nextKey == lastNotificationKey) return
        lastNotificationKey = nextKey

        val nm = getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            nm.notify(NOTIFICATION_ID, buildNotification(settings, btConnected, btDeviceName))
        }
    }

    private fun buildNotification(
        settings: EqSettings,
        btConnected: Boolean,
        btDeviceName: String?,
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val toggleMasterIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, AudioService::class.java).apply { action = ACTION_TOGGLE_MASTER },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AudioService::class.java).apply { action = ACTION_STOP_SERVICE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val snap = captureHealthSnapshot()

        val statusSummary = buildString {
            if (!settings.isMasterEnabled) {
                append("Bypassed")
            } else {
                append(if (settings.dolbyModeEnabled) "Dolby ON (−2.5 dB)" else "Dolby OFF (−1.0 dB)")
                append(" • Sessions: ${snap.totalSessions}")
                append(" • Control: ${if (snap.hasControl) "OK" else "Reclaiming"}")
            }
            if (btConnected) {
                append(" • ")
                append(btDeviceName ?: "BT A2DP")
            }
        }

        val toggleActionLabel = if (settings.isMasterEnabled) {
            getString(R.string.notif_action_bypass)
        } else {
            getString(R.string.notif_action_enable)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_eq_notification)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(statusSummary)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openAppIntent)
            .addAction(0, toggleActionLabel, toggleMasterIntent)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)
            .build()
    }

    companion object {
        private const val TAG = "AudioService"
        private const val CHANNEL_ID = "neckband_eq_dsp_channel"
        private const val NOTIFICATION_ID = 1001
        private const val DSP_PRIORITY = Int.MAX_VALUE
        private const val CHANNEL_COUNT = 2
        private const val GLOBAL_SESSION_ID = 0
        private const val WATCHDOG_INTERVAL_MS = 1_500L

        private const val STATUS_STOPPED = "DSP Stopped • Sessions: 0 • hasControl: false"

        private val _dspStatusText = MutableStateFlow(STATUS_STOPPED)
        val dspStatusText: StateFlow<String> = _dspStatusText.asStateFlow()

        const val ACTION_START_SERVICE = "com.example.action.START_EQ_SERVICE"
        const val ACTION_STOP_SERVICE = "com.example.action.STOP_EQ_SERVICE"
        const val ACTION_TOGGLE_MASTER = "com.example.action.TOGGLE_MASTER_EQ"
        const val ACTION_SET_DOLBY_MODE = "com.example.action.SET_DOLBY_MODE"
        const val ACTION_TOGGLE_PRESET = "com.example.action.TOGGLE_Z2_BOAT_PRESET"
        const val ACTION_ATTACH_SESSION = "com.example.action.ATTACH_AUDIO_SESSION"
        const val ACTION_DETACH_SESSION = "com.example.action.DETACH_AUDIO_SESSION"

        const val EXTRA_SESSION_ID = "extra_audio_session_id"
        const val EXTRA_SESSION_PACKAGE = "extra_audio_session_package"
        const val EXTRA_DOLBY_MODE_ENABLED = "extra_dolby_mode_enabled"

        fun start(context: Context) {
            val intent = Intent(context, AudioService::class.java).apply {
                action = ACTION_START_SERVICE
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, AudioService::class.java).apply {
                action = ACTION_STOP_SERVICE
            }
            context.startService(intent)
        }
    }
}
