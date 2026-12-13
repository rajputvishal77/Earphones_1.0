package com.example

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DashboardCustomize
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SurroundSound
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.EqUiState
import com.example.ui.EqViewModel
import com.example.ui.components.AcousticHeroCard
import com.example.ui.components.BackgroundServiceCard
import com.example.ui.components.ConsoleHeaderStrip
import com.example.ui.components.ManualEqRackCard
import com.example.ui.components.OutputStageCard
import com.example.ui.theme.NeckbandEqTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )

        setContent {
            val darkTheme = isSystemInDarkTheme()
            NeckbandEqTheme(
                darkTheme = darkTheme,
                dynamicColor = true,
            ) {
                EqualizerConsoleRoute()
            }
        }
    }
}

@Composable
fun EqualizerConsoleRoute(
    viewModel: EqViewModel = viewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val dspStatusText by AudioService.dspStatusText.collectAsStateWithLifecycle()

    fun checkBatteryUnrestricted(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
    }

    var isBatteryUnrestricted by remember { mutableStateOf(checkBatteryUnrestricted()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isBatteryUnrestricted = checkBatteryUnrestricted()
                viewModel.refreshBluetoothStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var hasNotificationPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            },
        )
    }

    val initialPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasNotificationPermission = results[Manifest.permission.POST_NOTIFICATIONS]
                ?: hasNotificationPermission
        }
        viewModel.refreshBluetoothStatus()
        if (uiState.settings.isMasterEnabled && !uiState.isServiceRunning) {
            viewModel.startAudioService()
        }
    }

    val btPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.refreshBluetoothStatus()
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotificationPermission = granted
        if (granted && uiState.settings.isMasterEnabled && !uiState.isServiceRunning) {
            viewModel.startAudioService()
        }
    }

    LaunchedEffect(Unit) {
        val missingPermissions = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.BLUETOOTH_CONNECT,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
        }

        if (missingPermissions.isNotEmpty()) {
            initialPermissionLauncher.launch(missingPermissions.toTypedArray())
        } else {
            viewModel.refreshBluetoothStatus()
            if (uiState.settings.isMasterEnabled && !uiState.isServiceRunning) {
                viewModel.startAudioService()
            }
        }
    }

    EqualizerConsoleScreen(
        uiState = uiState,
        dspStatusText = dspStatusText,
        needsNotificationPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasNotificationPermission,
        isBatteryUnrestricted = isBatteryUnrestricted,
        canPinQuickTile = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
        onToggleMaster = viewModel::toggleMasterEnabled,
        onToggleDolbyMode = viewModel::toggleDolbyMode,
        onToggleZ2BoatPreset = viewModel::toggleZ2BoatPreset,
        onBandGainChange = viewModel::setBandGain,
        onResetFlat = viewModel::resetFlat,
        onPreAmpChange = viewModel::setPreAmpGain,
        onToggleBassBoost = viewModel::toggleBassBoost,
        onRefreshBluetooth = viewModel::refreshBluetoothStatus,
        onToggleService = {
            if (uiState.isServiceRunning) {
                viewModel.stopAudioService()
            } else {
                viewModel.startAudioService()
            }
        },
        onPinQuickTile = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val statusBarManager = context.getSystemService(StatusBarManager::class.java)
                statusBarManager?.requestAddTileService(
                    ComponentName(context, EqQuickTileService::class.java),
                    context.getString(R.string.quick_tile_label),
                    Icon.createWithResource(context, R.drawable.ic_eq_notification),
                    ContextCompat.getMainExecutor(context),
                ) { /* User responded to system Add Quick Settings Tile dialog */ }
            }
        },
        onPinDolbyTile = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val statusBarManager = context.getSystemService(StatusBarManager::class.java)
                statusBarManager?.requestAddTileService(
                    ComponentName(context, DolbyModeTileService::class.java),
                    context.getString(R.string.dolby_tile_label),
                    Icon.createWithResource(context, R.drawable.ic_eq_notification),
                    ContextCompat.getMainExecutor(context),
                ) { /* User responded to system Add Dolby Tile dialog */ }
            }
        },
        onOpenBatterySettings = {
            val appDetailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
            val batteryListIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            runCatching { context.startActivity(appDetailsIntent) }
                .onFailure { runCatching { context.startActivity(batteryListIntent) } }
        },
        onRequestBluetoothPermission = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                btPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
            }
        },
        onRequestNotificationPermission = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
    )
}

@Composable
fun EqualizerConsoleScreen(
    uiState: EqUiState,
    dspStatusText: String,
    needsNotificationPermission: Boolean,
    isBatteryUnrestricted: Boolean,
    canPinQuickTile: Boolean,
    onToggleMaster: (Boolean) -> Unit,
    onToggleDolbyMode: (Boolean) -> Unit,
    onToggleZ2BoatPreset: (Boolean) -> Unit,
    onBandGainChange: (Int, Float) -> Unit,
    onResetFlat: () -> Unit,
    onPreAmpChange: (Float) -> Unit,
    onToggleBassBoost: (Boolean) -> Unit,
    onRefreshBluetooth: () -> Unit,
    onToggleService: () -> Unit,
    onPinQuickTile: () -> Unit,
    onPinDolbyTile: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val primaryGlow = colorScheme.primary
    val secondaryGlow = colorScheme.secondary
    val bgColor = colorScheme.background

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = bgColor,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(bgColor)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                primaryGlow.copy(alpha = if (uiState.settings.isMasterEnabled) 0.12f else 0.03f),
                                bgColor.copy(alpha = 0f),
                            ),
                            center = Offset(size.width * 0.85f, size.height * 0.06f),
                            radius = size.width * 0.85f,
                        ),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                secondaryGlow.copy(alpha = if (uiState.bluetoothStatus.isConnected) 0.10f else 0.03f),
                                bgColor.copy(alpha = 0f),
                            ),
                            center = Offset(size.width * 0.10f, size.height * 0.22f),
                            radius = size.width * 0.70f,
                        ),
                    )
                }
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "header_strip") {
                    ConsoleHeaderStrip(
                        isMasterEnabled = uiState.settings.isMasterEnabled,
                        btStatus = uiState.bluetoothStatus,
                        dspStatus = uiState.dspStatus,
                        onToggleMaster = onToggleMaster,
                        onRefreshBluetooth = onRefreshBluetooth,
                        onRequestBtPermission = onRequestBluetoothPermission,
                    )
                }

                item(key = "live_dsp_status") {
                    LiveDspStatusIndicatorCard(
                        dspStatusText = dspStatusText,
                        isServiceRunning = uiState.isServiceRunning,
                        isMasterEnabled = uiState.settings.isMasterEnabled,
                        dolbyModeEnabled = uiState.settings.dolbyModeEnabled,
                    )
                }

                item(key = "dolby_atmos_mode") {
                    DolbyAtmosModeCard(
                        dolbyModeEnabled = uiState.settings.dolbyModeEnabled,
                        canPinDolbyTile = canPinQuickTile,
                        onToggleDolbyMode = onToggleDolbyMode,
                        onPinDolbyTile = onPinDolbyTile,
                    )
                }

                item(key = "acoustic_hero") {
                    AcousticHeroCard(
                        settings = uiState.settings,
                        onToggleZ2BoatPreset = onToggleZ2BoatPreset,
                    )
                }

                item(key = "manual_eq_rack") {
                    ManualEqRackCard(
                        bandGains = uiState.settings.bandGains,
                        masterEnabled = uiState.settings.isMasterEnabled,
                        isZ2CalActive = uiState.settings.z2BoatPresetEnabled,
                        onBandGainChange = onBandGainChange,
                        onApplyZ2Preset = { onToggleZ2BoatPreset(true) },
                        onResetFlat = onResetFlat,
                    )
                }

                item(key = "output_stage") {
                    OutputStageCard(
                        preAmpGainDb = uiState.settings.preAmpGainDb,
                        dolbyModeEnabled = uiState.settings.dolbyModeEnabled,
                        bassBoostEnabled = uiState.settings.bassBoostEnabled,
                        masterEnabled = uiState.settings.isMasterEnabled,
                        onPreAmpChange = onPreAmpChange,
                        onBassBoostToggle = onToggleBassBoost,
                    )
                }

                item(key = "stereo_phase_check") {
                    StereoPhaseCheckCard()
                }

                item(key = "background_service") {
                    BackgroundServiceCard(
                        isServiceRunning = uiState.isServiceRunning,
                        needsNotificationPermission = needsNotificationPermission,
                        isBatteryUnrestricted = isBatteryUnrestricted,
                        canPinQuickTile = canPinQuickTile,
                        onToggleService = onToggleService,
                        onPinQuickTile = onPinQuickTile,
                        onOpenBatterySettings = onOpenBatterySettings,
                        onRequestNotificationPermission = onRequestNotificationPermission,
                    )
                }
            }
        }
    }
}

/**
 * Live On-Screen DSP Status Indicator backed by [AudioService.dspStatusText] (`StateFlow<String>`).
 * Displays active session count (Global Session 0 + dedicated app sessions) and live `hasControl()`
 * state so users can verify the EQ is actively processing audio.
 */
@Composable
fun LiveDspStatusIndicatorCard(
    dspStatusText: String,
    isServiceRunning: Boolean,
    isMasterEnabled: Boolean,
    dolbyModeEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val hasControl = dspStatusText.contains("hasControl: true", ignoreCase = true)
    val isActivelyProcessing = isServiceRunning && isMasterEnabled && hasControl
    val isReclaiming = isServiceRunning && isMasterEnabled && !hasControl

    val accentColor by animateColorAsState(
        targetValue = when {
            isActivelyProcessing -> colorScheme.primary
            isReclaiming -> colorScheme.tertiary
            else -> colorScheme.onSurfaceVariant
        },
        label = "dsp_status_accent",
    )

    val containerColor by animateColorAsState(
        targetValue = when {
            isActivelyProcessing -> colorScheme.primaryContainer.copy(alpha = 0.42f)
            isReclaiming -> colorScheme.tertiaryContainer.copy(alpha = 0.48f)
            else -> colorScheme.surfaceContainerLow
        },
        label = "dsp_status_container",
    )

    val badgeLabel = when {
        isActivelyProcessing -> stringResource(R.string.dsp_badge_live)
        isReclaiming -> stringResource(R.string.dsp_badge_reclaiming)
        !isServiceRunning -> stringResource(R.string.dsp_badge_stopped)
        else -> stringResource(R.string.dsp_badge_bypassed)
    }

    val watchdogTag = if (dolbyModeEnabled) {
        stringResource(R.string.dsp_watchdog_active_tag)
    } else {
        stringResource(R.string.dsp_watchdog_paused_tag)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dsp_status_indicator"),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(
            width = 0.75.dp,
            color = if (isActivelyProcessing || isReclaiming) {
                accentColor.copy(alpha = 0.55f)
            } else {
                colorScheme.outlineVariant
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (isReclaiming) Icons.Filled.Warning else Icons.Filled.GraphicEq,
                contentDescription = stringResource(R.string.dsp_status_icon_desc),
                tint = accentColor,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accentColor),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = accentColor,
                    )
                    Text(
                        text = watchdogTag,
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = dspStatusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Dolby Atmos Mode Toggle Card:
 * - ON (Default): -2.5 dB Pre-Amp + Dolby-balanced Z2-to-boAt 122 ANC curve + 1.5s Watchdog active.
 * - OFF: -1.0 dB Pre-Amp + fuller bass-compensated curve + Watchdog paused to save battery.
 * Also includes a 1-tap button to pin [DolbyModeTileService] into the Quick Settings shade.
 */
@Composable
fun DolbyAtmosModeCard(
    dolbyModeEnabled: Boolean,
    canPinDolbyTile: Boolean,
    onToggleDolbyMode: (Boolean) -> Unit,
    onPinDolbyTile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current

    val accentColor by animateColorAsState(
        targetValue = if (dolbyModeEnabled) colorScheme.primary else colorScheme.secondary,
        label = "dolby_mode_accent",
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dolby_mode_card"),
        shape = RoundedCornerShape(22.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 0.75.dp,
            color = accentColor.copy(alpha = 0.45f),
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(accentColor.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SurroundSound,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.dolby_mode_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurface,
                        )
                        Text(
                            text = if (dolbyModeEnabled) {
                                stringResource(R.string.dolby_mode_on_summary)
                            } else {
                                stringResource(R.string.dolby_mode_off_summary)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = accentColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))
                val switchDesc = stringResource(R.string.dolby_mode_toggle_desc)
                Switch(
                    checked = dolbyModeEnabled,
                    onCheckedChange = { enabled ->
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleDolbyMode(enabled)
                    },
                    modifier = Modifier
                        .testTag("dolby_mode_switch")
                        .semantics { contentDescription = switchDesc },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colorScheme.onPrimary,
                        checkedTrackColor = colorScheme.primary,
                    ),
                )
            }

            if (canPinDolbyTile) {
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.dolby_tile_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = onPinDolbyTile,
                        modifier = Modifier.testTag("pin_dolby_tile_button"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colorScheme.surfaceVariant.copy(alpha = 0.78f),
                            contentColor = colorScheme.onSurface,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DashboardCustomize,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.add_dolby_tile_button),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}

private enum class PhaseTestMode {
    LEFT_ONLY,
    RIGHT_ONLY,
    IN_PHASE,
    OUT_OF_PHASE,
}

/**
 * Stereo Channel & Polarity / Phase Check Card:
 * Plays a 3-second 80 Hz stereo sine wave via [AudioTrack] (48000 Hz, ENCODING_PCM_16BIT,
 * CHANNEL_OUT_STEREO) to verify Left/Right channel wiring and diagnose out-of-phase drivers:
 * - Left Only: Left plays 80 Hz sine wave, Right is silent (`0`).
 * - Right Only: Right plays 80 Hz sine wave, Left is silent (`0`).
 * - In-Phase: Left and Right channels play identical 80 Hz sine waves.
 * - Out-of-Phase: Right channel samples are inverted (`sample * -1`).
 */
@Composable
fun StereoPhaseCheckCard(
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var activeMode by remember { mutableStateOf<PhaseTestMode?>(null) }
    var playbackJob by remember { mutableStateOf<Job?>(null) }

    fun stopPhaseTone() {
        playbackJob?.cancel()
        playbackJob = null
        activeMode = null
    }

    fun startPhaseTone(mode: PhaseTestMode) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (activeMode == mode) {
            stopPhaseTone()
            return
        }

        playbackJob?.cancel()
        activeMode = mode
        playbackJob = scope.launch {
            try {
                play80HzStereoPhaseTone(mode = mode)
            } finally {
                if (activeMode == mode) {
                    activeMode = null
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            playbackJob?.cancel()
            playbackJob = null
        }
    }

    val isLeftPlaying = activeMode == PhaseTestMode.LEFT_ONLY
    val isRightPlaying = activeMode == PhaseTestMode.RIGHT_ONLY
    val isInPhasePlaying = activeMode == PhaseTestMode.IN_PHASE
    val isOutOfPhasePlaying = activeMode == PhaseTestMode.OUT_OF_PHASE

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("stereo_phase_check_card"),
        shape = RoundedCornerShape(22.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 0.75.dp,
            color = if (activeMode != null) {
                colorScheme.primary.copy(alpha = 0.55f)
            } else {
                colorScheme.outlineVariant
            },
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Hearing,
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.phase_check_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurface,
                    )
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colorScheme.surfaceVariant.copy(alpha = 0.8f),
                ) {
                    Text(
                        text = stringResource(R.string.phase_check_spec_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Left & Right isolated channel buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = { startPhaseTone(PhaseTestMode.LEFT_ONLY) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("phase_test_left_button"),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (isLeftPlaying) {
                                colorScheme.secondary
                            } else {
                                colorScheme.secondaryContainer.copy(alpha = 0.78f)
                            },
                            contentColor = if (isLeftPlaying) {
                                colorScheme.onSecondary
                            } else {
                                colorScheme.onSecondaryContainer
                            },
                        ),
                    ) {
                        Icon(
                            imageVector = if (isLeftPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isLeftPlaying) {
                                stringResource(R.string.phase_left_playing)
                            } else {
                                stringResource(R.string.phase_left_button)
                            },
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    FilledTonalButton(
                        onClick = { startPhaseTone(PhaseTestMode.RIGHT_ONLY) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("phase_test_right_button"),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (isRightPlaying) {
                                colorScheme.secondary
                            } else {
                                colorScheme.secondaryContainer.copy(alpha = 0.78f)
                            },
                            contentColor = if (isRightPlaying) {
                                colorScheme.onSecondary
                            } else {
                                colorScheme.onSecondaryContainer
                            },
                        ),
                    ) {
                        Icon(
                            imageVector = if (isRightPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isRightPlaying) {
                                stringResource(R.string.phase_right_playing)
                            } else {
                                stringResource(R.string.phase_right_button)
                            },
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // In-Phase & Out-of-Phase stereo polarity buttons
                FilledTonalButton(
                    onClick = { startPhaseTone(PhaseTestMode.IN_PHASE) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("phase_test_in_phase_button"),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (isInPhasePlaying) {
                            colorScheme.primary
                        } else {
                            colorScheme.primaryContainer.copy(alpha = 0.78f)
                        },
                        contentColor = if (isInPhasePlaying) {
                            colorScheme.onPrimary
                        } else {
                            colorScheme.onPrimaryContainer
                        },
                    ),
                ) {
                    Icon(
                        imageVector = if (isInPhasePlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isInPhasePlaying) {
                            stringResource(R.string.phase_in_phase_playing)
                        } else {
                            stringResource(R.string.phase_in_phase_button)
                        },
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                FilledTonalButton(
                    onClick = { startPhaseTone(PhaseTestMode.OUT_OF_PHASE) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("phase_test_out_of_phase_button"),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (isOutOfPhasePlaying) {
                            colorScheme.tertiary
                        } else {
                            colorScheme.tertiaryContainer.copy(alpha = 0.78f)
                        },
                        contentColor = if (isOutOfPhasePlaying) {
                            colorScheme.onTertiary
                        } else {
                            colorScheme.onTertiaryContainer
                        },
                    ),
                ) {
                    Icon(
                        imageVector = if (isOutOfPhasePlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isOutOfPhasePlaying) {
                            stringResource(R.string.phase_out_of_phase_playing)
                        } else {
                            stringResource(R.string.phase_out_of_phase_button)
                        },
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("phase_check_diagnostic_note"),
                shape = RoundedCornerShape(12.dp),
                color = colorScheme.surfaceVariant.copy(alpha = 0.55f),
            ) {
                Text(
                    text = stringResource(R.string.phase_check_diagnostic_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                )
            }
        }
    }
}

/**
 * Generates and plays a 3-second 80 Hz stereo sine wave using [AudioTrack]
 * (48000 Hz, [AudioFormat.ENCODING_PCM_16BIT], [AudioFormat.CHANNEL_OUT_STEREO]).
 * Applies a 25 ms fade-in/fade-out to avoid audible clicks.
 */
private suspend fun play80HzStereoPhaseTone(mode: PhaseTestMode) = withContext(Dispatchers.IO) {
    val sampleRate = 48_000
    val durationSeconds = 3
    val frequencyHz = 80.0
    val totalFrames = sampleRate * durationSeconds
    val fadeFrames = (sampleRate * 0.025).toInt() // 25 ms click-free fade
    val maxAmplitude = 0.65 * Short.MAX_VALUE

    val minBufBytes = AudioTrack.getMinBufferSize(
        sampleRate,
        AudioFormat.CHANNEL_OUT_STEREO,
        AudioFormat.ENCODING_PCM_16BIT,
    ).coerceAtLeast(sampleRate / 10 * 4)

    val audioTrack = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build(),
        )
        .setBufferSizeInBytes(minBufBytes)
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()

    try {
        audioTrack.play()
        val chunkFrames = 2_400 // 50 ms per chunk for responsive cancellation
        val pcmChunk = ShortArray(chunkFrames * 2)
        var frameOffset = 0

        while (frameOffset < totalFrames && isActive) {
            val framesThisChunk = minOf(chunkFrames, totalFrames - frameOffset)
            for (i in 0 until framesThisChunk) {
                val frameIdx = frameOffset + i
                val envelope = when {
                    frameIdx < fadeFrames -> frameIdx.toDouble() / fadeFrames
                    frameIdx > totalFrames - fadeFrames -> (totalFrames - frameIdx).toDouble() / fadeFrames
                    else -> 1.0
                }.coerceIn(0.0, 1.0)

                val angle = 2.0 * PI * frequencyHz * frameIdx / sampleRate
                val sample = (sin(angle) * maxAmplitude * envelope)
                    .toInt()
                    .coerceIn(-32767, 32767)
                    .toShort()

                when (mode) {
                    PhaseTestMode.LEFT_ONLY -> {
                        pcmChunk[i * 2] = sample
                        pcmChunk[i * 2 + 1] = 0
                    }

                    PhaseTestMode.RIGHT_ONLY -> {
                        pcmChunk[i * 2] = 0
                        pcmChunk[i * 2 + 1] = sample
                    }

                    PhaseTestMode.IN_PHASE -> {
                        pcmChunk[i * 2] = sample
                        pcmChunk[i * 2 + 1] = sample
                    }

                    PhaseTestMode.OUT_OF_PHASE -> {
                        pcmChunk[i * 2] = sample
                        pcmChunk[i * 2 + 1] = (sample * -1).toShort()
                    }
                }
            }

            val written = audioTrack.write(pcmChunk, 0, framesThisChunk * 2)
            if (written < 0) break
            frameOffset += framesThisChunk
        }
    } catch (e: CancellationException) {
        throw e
    } finally {
        runCatching {
            if (audioTrack.playState == AudioTrack.PLAYSTATE_PLAYING) {
                audioTrack.pause()
                audioTrack.flush()
                audioTrack.stop()
            }
            audioTrack.release()
        }
    }
}
