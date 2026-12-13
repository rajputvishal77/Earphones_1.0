package com.example

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Icon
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
    onToggleZ2BoatPreset: (Boolean) -> Unit,
    onBandGainChange: (Int, Float) -> Unit,
    onResetFlat: () -> Unit,
    onPreAmpChange: (Float) -> Unit,
    onToggleBassBoost: (Boolean) -> Unit,
    onRefreshBluetooth: () -> Unit,
    onToggleService: () -> Unit,
    onPinQuickTile: () -> Unit,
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
                        bassBoostEnabled = uiState.settings.bassBoostEnabled,
                        masterEnabled = uiState.settings.isMasterEnabled,
                        onPreAmpChange = onPreAmpChange,
                        onBassBoostToggle = onToggleBassBoost,
                    )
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
 * state so users can verify the EQ is actively processing audio alongside Dolby Atmos.
 */
@Composable
fun LiveDspStatusIndicatorCard(
    dspStatusText: String,
    isServiceRunning: Boolean,
    isMasterEnabled: Boolean,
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
                        text = stringResource(R.string.dsp_watchdog_tag),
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
