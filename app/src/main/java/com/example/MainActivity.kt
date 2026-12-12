package com.example

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.EqUiState
import com.example.ui.EqViewModel
import com.example.ui.components.BackgroundServiceCard
import com.example.ui.components.BluetoothStatusCard
import com.example.ui.components.ConsoleHeader
import com.example.ui.components.FrequencyResponseCard
import com.example.ui.components.ManualEqRackCard
import com.example.ui.components.OutputStageCard
import com.example.ui.components.Z2BoatCalibrationCard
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
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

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
        needsNotificationPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasNotificationPermission,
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
    needsNotificationPermission: Boolean,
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
                                primaryGlow.copy(alpha = if (uiState.settings.isMasterEnabled) 0.14f else 0.04f),
                                bgColor.copy(alpha = 0f),
                            ),
                            center = Offset(size.width * 0.85f, size.height * 0.08f),
                            radius = size.width * 0.9f,
                        ),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                secondaryGlow.copy(alpha = if (uiState.bluetoothStatus.isConnected) 0.12f else 0.04f),
                                bgColor.copy(alpha = 0f),
                            ),
                            center = Offset(size.width * 0.12f, size.height * 0.24f),
                            radius = size.width * 0.75f,
                        ),
                    )
                }
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "header") {
                    ConsoleHeader(
                        isMasterEnabled = uiState.settings.isMasterEnabled,
                        onToggleMaster = onToggleMaster,
                    )
                }

                item(key = "bluetooth_status") {
                    BluetoothStatusCard(
                        status = uiState.bluetoothStatus,
                        onRefresh = onRefreshBluetooth,
                        onRequestBtPermission = onRequestBluetoothPermission,
                    )
                }

                item(key = "frequency_response") {
                    FrequencyResponseCard(
                        settings = uiState.settings,
                        dspStatus = uiState.dspStatus,
                    )
                }

                item(key = "z2_boat_calibration") {
                    Z2BoatCalibrationCard(
                        enabled = uiState.settings.z2BoatPresetEnabled,
                        masterEnabled = uiState.settings.isMasterEnabled,
                        onToggle = onToggleZ2BoatPreset,
                    )
                }

                item(key = "manual_eq_rack") {
                    ManualEqRackCard(
                        bandGains = uiState.settings.bandGains,
                        masterEnabled = uiState.settings.isMasterEnabled,
                        onBandGainChange = onBandGainChange,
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
                        canPinQuickTile = canPinQuickTile,
                        onToggleService = onToggleService,
                        onPinQuickTile = onPinQuickTile,
                        onRequestNotificationPermission = onRequestNotificationPermission,
                    )
                }
            }
        }
    }
}
