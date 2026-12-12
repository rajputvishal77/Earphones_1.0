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
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Manifest-registered receiver for [AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION] and
 * [AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION] broadcasts emitted by media players
 * (Spotify, YouTube, YouTube Music, Poweramp, local players, etc.).
 *
 * Forwards valid per-app audio session IDs (> 0) to [AudioService] so each player gets its own
 * [DynamicsProcessing] instance without touching global Session 0 (avoiding Dolby Atmos conflict).
 */
class AudioSessionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val sessionId = intent.getIntExtra(
            AudioEffect.EXTRA_AUDIO_SESSION,
            AudioEffect.ERROR_BAD_VALUE,
        )
        // Strictly ignore global session 0 or invalid IDs to avoid Dolby Atmos conflict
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
 * Dolby-Atmos-safe Foreground Service that attaches [DynamicsProcessing] exclusively to
 * individual media app audio sessions (never global Session 0).
 *
 * Architecture:
 * - Hooks into individual player sessions via [AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION]
 *   broadcasts and [AudioManager.registerAudioPlaybackCallback].
 * - Maintains a [ConcurrentHashMap] of per-session [DynamicsProcessing] instances created with
 *   priority [Int.MAX_VALUE] and cleanly releases each instance when its session closes.
 * - Default calibration for OnePlus Bullets Wireless Z2 -> 13mm boAt BassHeads 122 ANC drivers:
 *   -4.5 dB Dolby-safe Pre-Amp, exact 10-band curve (31 Hz to 16 kHz), and -1.0 dB Limiter.
 */
class AudioService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var audioManager: AudioManager

    // Per-app audio session maps (keys are strictly > 0; Session 0 is never used)
    private val activeDynamicsSessions = ConcurrentHashMap<Int, DynamicsProcessing>()
    private val activeLegacySessions = ConcurrentHashMap<Int, Equalizer>()
    private val sessionPackages = ConcurrentHashMap<Int, String>()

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
            // Never attach to global session 0 (Dolby Atmos owns session 0 on OnePlus 9R)
            if (sessionId <= 0) return

            val pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
            if (pkg == packageName) return

            when (action) {
                AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
                    attachToSession(sessionId, pkg)
                }

                AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> {
                    detachFromSession(sessionId)
                }
            }
        }
    }

    private val playbackCallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
                handlePlaybackConfigsChanged(configs)
            }
        }
    } else {
        null
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        EqRepository.acquireBluetoothMonitor(applicationContext)
        createNotificationChannel()
        EqRepository.updateServiceRunning(true)

        registerAudioSessionHooks()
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

            ACTION_TOGGLE_PRESET -> {
                val current = EqRepository.settings.value.z2BoatPresetEnabled
                EqRepository.setZ2BoatPreset(!current)
            }

            ACTION_ATTACH_SESSION -> {
                val sessionId = intent.getIntExtra(EXTRA_SESSION_ID, AudioEffect.ERROR_BAD_VALUE)
                val pkg = intent.getStringExtra(EXTRA_SESSION_PACKAGE)
                if (sessionId > 0) attachToSession(sessionId, pkg)
            }

            ACTION_DETACH_SESSION -> {
                val sessionId = intent.getIntExtra(EXTRA_SESSION_ID, AudioEffect.ERROR_BAD_VALUE)
                if (sessionId > 0) detachFromSession(sessionId)
            }
        }

        val currentSettings = EqRepository.settings.value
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

        // Scan currently active playback configurations on start
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { handlePlaybackConfigsChanged(audioManager.activePlaybackConfigurations) }
        }

        applySettingsToAllSessions(currentSettings, forceAll = lastAppliedSettings == null)

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        unregisterAudioSessionHooks()
        releaseAllSessions()
        EqRepository.releaseBluetoothMonitor()
        EqRepository.updateServiceRunning(false)
        EqRepository.updateDspStatus(DspEngineStatus.Inactive)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun registerAudioSessionHooks() {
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

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            playbackCallback?.let { cb ->
                audioManager.registerAudioPlaybackCallback(cb, mainHandler)
            }
        }
    }

    private fun unregisterAudioSessionHooks() {
        runCatching { unregisterReceiver(sessionBroadcastReceiver) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            playbackCallback?.let { cb ->
                runCatching { audioManager.unregisterAudioPlaybackCallback(cb) }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun handlePlaybackConfigsChanged(configs: List<AudioPlaybackConfiguration>) {
        var hasActiveMediaPlayback = false

        for (config in configs) {
            val usage = config.audioAttributes.usage
            val isMediaUsage = usage == AudioAttributes.USAGE_MEDIA ||
                usage == AudioAttributes.USAGE_GAME ||
                usage == AudioAttributes.USAGE_UNKNOWN
            if (!isMediaUsage) continue

            hasActiveMediaPlayback = true

            // Inspect hidden session ID when accessible on OEM builds (safe reflection fallback;
            // primary capture is ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            val discoveredSessionId = extractSessionIdCompat(config)
            if (discoveredSessionId != null && discoveredSessionId > 0) {
                attachToSession(discoveredSessionId, sessionPackages[discoveredSessionId])
            }
        }

        // When playback becomes active on OnePlus 9R / OxygenOS, re-assert EQ parameters
        // on all hooked app sessions so Dolby Atmos transitions never drop our tuning.
        if (hasActiveMediaPlayback && EqRepository.settings.value.isMasterEnabled) {
            applySettingsToAllSessions(EqRepository.settings.value, forceAll = true)
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun extractSessionIdCompat(config: AudioPlaybackConfiguration): Int? {
        return runCatching {
            val method = config.javaClass.getDeclaredMethod("getAudioSessionId")
            method.isAccessible = true
            (method.invoke(config) as? Int)?.takeIf { it > 0 }
        }.getOrNull()
    }

    private fun attachToSession(sessionId: Int, pkg: String?) {
        // Hard guard: never touch global audio session 0
        if (sessionId <= 0) return

        if (!pkg.isNullOrBlank()) {
            sessionPackages[sessionId] = pkg
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val existing = activeDynamicsSessions[sessionId]
            if (existing != null) {
                applySettingsToDynamicsSession(
                    dp = existing,
                    settings = EqRepository.settings.value,
                    previous = null,
                    forceAll = true,
                )
                publishDspStatus()
                return
            }

            try {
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

                // Attach per-app DynamicsProcessing with Int.MAX_VALUE priority
                val dp = DynamicsProcessing(DSP_PRIORITY, sessionId, config)

                // Enable Limiter at -1.0 dB threshold so Dolby Atmos + EQ never clips 13mm boAt drivers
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

                val replaced = activeDynamicsSessions.put(sessionId, dp)
                replaced?.let { old ->
                    runCatching {
                        old.enabled = false
                        old.release()
                    }
                }

                applySettingsToDynamicsSession(
                    dp = dp,
                    settings = EqRepository.settings.value,
                    previous = null,
                    forceAll = true,
                )
                Log.i(TAG, "Attached DynamicsProcessing to session $sessionId (${pkg ?: "unknown"})")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to attach DynamicsProcessing to session $sessionId: ${e.message}")
            }
        } else {
            if (!activeLegacySessions.containsKey(sessionId)) {
                try {
                    val eq = Equalizer(DSP_PRIORITY, sessionId)
                    activeLegacySessions[sessionId] = eq
                    applySettingsToLegacySession(eq, EqRepository.settings.value)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to attach legacy Equalizer to session $sessionId: ${e.message}")
                }
            }
        }

        publishDspStatus()
        val bt = EqRepository.bluetoothStatus.value
        updateNotificationIfChanged(EqRepository.settings.value, bt.isConnected, bt.deviceName)
    }

    private fun detachFromSession(sessionId: Int) {
        if (sessionId <= 0) return

        sessionPackages.remove(sessionId)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            activeDynamicsSessions.remove(sessionId)?.let { dp ->
                runCatching {
                    dp.enabled = false
                    dp.release()
                }
                Log.i(TAG, "Released DynamicsProcessing for closed session $sessionId")
            }
        } else {
            activeLegacySessions.remove(sessionId)?.let { eq ->
                runCatching {
                    eq.enabled = false
                    eq.release()
                }
            }
        }

        publishDspStatus()
        val bt = EqRepository.bluetoothStatus.value
        updateNotificationIfChanged(EqRepository.settings.value, bt.isConnected, bt.deviceName)
    }

    private fun releaseAllSessions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            activeDynamicsSessions.keys.toList().forEach { id ->
                activeDynamicsSessions.remove(id)?.let { dp ->
                    runCatching {
                        dp.enabled = false
                        dp.release()
                    }
                }
            }
        }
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

                applySettingsToAllSessions(settings, forceAll = btJustConnected)
                updateNotificationIfChanged(settings, btStatus.isConnected, btStatus.deviceName)
            }
        }
    }

    private fun applySettingsToAllSessions(settings: EqSettings, forceAll: Boolean) {
        val previous = lastAppliedSettings
        if (!forceAll && previous == settings) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val deadSessionIds = mutableListOf<Int>()
            activeDynamicsSessions.forEach { (sessionId, dp) ->
                val ok = applySettingsToDynamicsSession(dp, settings, previous, forceAll)
                if (!ok) deadSessionIds.add(sessionId)
            }
            deadSessionIds.forEach { detachFromSession(it) }
        } else {
            val deadSessionIds = mutableListOf<Int>()
            activeLegacySessions.forEach { (sessionId, eq) ->
                val ok = applySettingsToLegacySession(eq, settings)
                if (!ok) deadSessionIds.add(sessionId)
            }
            deadSessionIds.forEach { detachFromSession(it) }
        }

        lastAppliedSettings = settings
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

            // 1. Dolby-safe Pre-Amp gain (-4.5 dB default)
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

            // 3. Post-EQ: Exact 10-band Z2-to-boAt 122 ANC curve (31 Hz to 16 kHz)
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
            Log.w(TAG, "Removing stale DynamicsProcessing session after error: ${e.message}")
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

    private fun activeSessionCount(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            activeDynamicsSessions.size
        } else {
            activeLegacySessions.size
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
        val count = activeSessionCount()
        if (count > 0) {
            EqRepository.updateDspStatus(
                DspEngineStatus.Active(
                    engineName = "Dolby-Safe DSP",
                    activeSessionCount = count,
                    activeAppLabel = resolveActiveAppLabel(),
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
        val count = activeSessionCount()
        val app = resolveActiveAppLabel().orEmpty()
        return "${settings.isMasterEnabled}|${settings.z2BoatPresetEnabled}|$count|$app|$btConnected|${btDeviceName.orEmpty()}"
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

        val sessionCount = activeSessionCount()
        val activeApp = resolveActiveAppLabel()

        val statusSummary = buildString {
            if (!settings.isMasterEnabled) {
                append("Bypassed")
            } else if (sessionCount > 0) {
                append(activeApp ?: "$sessionCount active player")
                if (sessionCount > 1) append(" (+${sessionCount - 1})")
                append(" • Dolby-Safe")
            } else {
                append("Listening for players • Dolby-Safe")
            }
            if (settings.isMasterEnabled && settings.z2BoatPresetEnabled) {
                append(" • Z2+boAt")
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

        const val ACTION_START_SERVICE = "com.example.action.START_EQ_SERVICE"
        const val ACTION_STOP_SERVICE = "com.example.action.STOP_EQ_SERVICE"
        const val ACTION_TOGGLE_MASTER = "com.example.action.TOGGLE_MASTER_EQ"
        const val ACTION_TOGGLE_PRESET = "com.example.action.TOGGLE_Z2_BOAT_PRESET"
        const val ACTION_ATTACH_SESSION = "com.example.action.ATTACH_AUDIO_SESSION"
        const val ACTION_DETACH_SESSION = "com.example.action.DETACH_AUDIO_SESSION"

        const val EXTRA_SESSION_ID = "extra_audio_session_id"
        const val EXTRA_SESSION_PACKAGE = "extra_audio_session_package"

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
