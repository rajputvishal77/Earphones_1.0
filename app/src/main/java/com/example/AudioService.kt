package com.example

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Optimized Foreground Service keeping Android's global [DynamicsProcessing] DSP session
 * attached to audio session 0 alive when the screen turns off.
 *
 * System & Battery Optimizations:
 * - Diffs incoming [EqSettings] against [lastAppliedSettings] so only changed DSP stages
 *   cross the audio HAL binder boundary (Limiter configured once at init).
 * - Deduplicates notification updates via [lastNotificationKey] so slider drags never spam
 *   NotificationManager.
 * - Shares a single reference-counted Bluetooth monitor via [EqRepository].
 * - Supports lock-screen / notification quick toggle ([ACTION_TOGGLE_MASTER]) without opening the app.
 */
class AudioService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var dynamicsProcessing: DynamicsProcessing? = null
    private var legacyEqualizer: Equalizer? = null

    private var lastAppliedSettings: EqSettings? = null
    private var lastNotificationKey: String? = null
    private var lastBluetoothConnected: Boolean = false

    override fun onCreate() {
        super.onCreate()
        EqRepository.acquireBluetoothMonitor(applicationContext)
        createNotificationChannel()
        EqRepository.updateServiceRunning(true)

        initAudioEngine()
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

        applySettingsToEngine(currentSettings, forceAll = lastAppliedSettings == null)

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        EqRepository.releaseBluetoothMonitor()
        releaseAudioEngine()
        EqRepository.updateServiceRunning(false)
        EqRepository.updateDspStatus(DspEngineStatus.Inactive)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun initAudioEngine() {
        releaseAudioEngine()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            initDynamicsProcessingApi28()
        } else {
            initLegacyEqualizer()
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun initDynamicsProcessingApi28() {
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

            val dp = DynamicsProcessing(DSP_PRIORITY, GLOBAL_AUDIO_SESSION_ID, config)

            // Configure Limiter once at -1.0 dB threshold to avoid redundant IPC calls during drags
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

            dynamicsProcessing = dp
            lastAppliedSettings = null
            applySettingsToEngine(EqRepository.settings.value, forceAll = true)
            EqRepository.updateDspStatus(
                DspEngineStatus.Active(
                    engineName = "DynamicsProcessing",
                    sessionId = GLOBAL_AUDIO_SESSION_ID,
                ),
            )
        } catch (e: Exception) {
            Log.w(TAG, "DynamicsProcessing session 0 attach failed: ${e.message}", e)
            dynamicsProcessing = null
            EqRepository.updateDspStatus(
                DspEngineStatus.Fallback(
                    reason = "Session 0 DSP restricted on this device audio HAL",
                ),
            )
        }
    }

    private fun initLegacyEqualizer() {
        try {
            val eq = Equalizer(DSP_PRIORITY, GLOBAL_AUDIO_SESSION_ID)
            legacyEqualizer = eq
            lastAppliedSettings = null
            applySettingsToEngine(EqRepository.settings.value, forceAll = true)
            EqRepository.updateDspStatus(
                DspEngineStatus.Active(
                    engineName = "Legacy Equalizer",
                    sessionId = GLOBAL_AUDIO_SESSION_ID,
                ),
            )
        } catch (e: Exception) {
            Log.w(TAG, "Legacy Equalizer attach failed: ${e.message}", e)
            legacyEqualizer = null
            EqRepository.updateDspStatus(
                DspEngineStatus.Fallback(reason = "Requires Android 9+ for DynamicsProcessing"),
            )
        }
    }

    private fun observeStateUpdates() {
        serviceScope.launch {
            combine(
                EqRepository.settings,
                EqRepository.bluetoothStatus,
            ) { settings, btStatus ->
                settings to btStatus
            }.collect { (settings, btStatus) ->
                // On OxygenOS (e.g., OnePlus 9R), switching output route from speaker to BT A2DP
                // can reset global session 0 effects; re-attach cleanly on BT connect.
                if (btStatus.isConnected && !lastBluetoothConnected && settings.isMasterEnabled) {
                    initAudioEngine()
                } else {
                    applySettingsToEngine(settings, forceAll = false)
                }
                lastBluetoothConnected = btStatus.isConnected
                updateNotificationIfChanged(settings, btStatus.isConnected, btStatus.deviceName)
            }
        }
    }

    private fun applySettingsToEngine(settings: EqSettings, forceAll: Boolean) {
        val previous = lastAppliedSettings
        if (!forceAll && previous == settings) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val dp = dynamicsProcessing ?: return
            try {
                if (forceAll || previous?.isMasterEnabled != settings.isMasterEnabled) {
                    dp.enabled = settings.isMasterEnabled
                }
                if (!settings.isMasterEnabled) {
                    lastAppliedSettings = settings
                    return
                }

                // Update Pre-Amp only when changed or re-enabling from bypass
                val reEnabled = previous?.isMasterEnabled == false
                if (forceAll || reEnabled || previous?.preAmpGainDb != settings.preAmpGainDb) {
                    dp.setInputGainAllChannelsTo(settings.preAmpGainDb)
                }

                // Update Pre-EQ (Bass Boost shelf) only when toggled or re-enabled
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

                // Update 10-band Post-EQ only when band gains changed or re-enabled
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

                lastAppliedSettings = settings
            } catch (e: Exception) {
                Log.e(TAG, "Error updating DynamicsProcessing parameters: ${e.message}", e)
            }
        } else {
            val eq = legacyEqualizer ?: return
            try {
                eq.enabled = settings.isMasterEnabled
                if (!settings.isMasterEnabled) {
                    lastAppliedSettings = settings
                    return
                }
                val numBands = eq.numberOfBands.toInt()
                val minLevel = eq.bandLevelRange[0].toInt()
                val maxLevel = eq.bandLevelRange[1].toInt()
                for (band in 0 until numBands) {
                    val centerHz = eq.getCenterFreq(band.toShort()) / 1000f
                    val gainDb = settings.evaluateResponseAtHz(centerHz)
                    val millibels = (gainDb * 100f).toInt().coerceIn(minLevel, maxLevel).toShort()
                    eq.setBandLevel(band.toShort(), millibels)
                }
                lastAppliedSettings = settings
            } catch (e: Exception) {
                Log.e(TAG, "Error updating legacy Equalizer: ${e.message}", e)
            }
        }
    }

    private fun releaseAudioEngine() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                dynamicsProcessing?.enabled = false
                dynamicsProcessing?.release()
            }
        }
        dynamicsProcessing = null

        runCatching {
            legacyEqualizer?.enabled = false
            legacyEqualizer?.release()
        }
        legacyEqualizer = null
        lastAppliedSettings = null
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
        return "${settings.isMasterEnabled}|${settings.z2BoatPresetEnabled}|$btConnected|${btDeviceName.orEmpty()}"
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

        val statusSummary = buildString {
            append(if (settings.isMasterEnabled) "Session 0 • Limiter -1dB" else "Bypassed")
            if (settings.isMasterEnabled && settings.z2BoatPresetEnabled) {
                append(" • Z2 + boAt 122")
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
        private const val GLOBAL_AUDIO_SESSION_ID = 0
        private const val DSP_PRIORITY = 100
        private const val CHANNEL_COUNT = 2

        const val ACTION_START_SERVICE = "com.example.action.START_EQ_SERVICE"
        const val ACTION_STOP_SERVICE = "com.example.action.STOP_EQ_SERVICE"
        const val ACTION_TOGGLE_MASTER = "com.example.action.TOGGLE_MASTER_EQ"
        const val ACTION_TOGGLE_PRESET = "com.example.action.TOGGLE_Z2_BOAT_PRESET"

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
