package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.DashboardCustomize
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.BluetoothAudioStatus
import com.example.audio.DspEngineStatus
import com.example.audio.EqBandSpec
import com.example.audio.EqConstants
import com.example.audio.EqSettings
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Compact flagship top bar + live Bluetooth A2DP telemetry strip tailored for 20:9 AMOLED displays.
 */
@Composable
fun ConsoleHeaderStrip(
    isMasterEnabled: Boolean,
    btStatus: BluetoothAudioStatus,
    dspStatus: DspEngineStatus,
    onToggleMaster: (Boolean) -> Unit,
    onRefreshBluetooth: () -> Unit,
    onRequestBtPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current

    val ledColor by animateColorAsState(
        targetValue = if (isMasterEnabled) colorScheme.primary else colorScheme.outline,
        label = "master_led_color",
    )

    val pulseAlpha = if (btStatus.isConnected) {
        val infiniteTransition = rememberInfiniteTransition(label = "bt_pulse")
        val animated by infiniteTransition.animateFloat(
            initialValue = 0.4f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(1300, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "bt_pulse_alpha",
        )
        animated
    } else {
        0.45f
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Row 1: App Title + Tactile Power Pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(ledColor),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium,
                        color = colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = when (dspStatus) {
                        is DspEngineStatus.Active -> {
                            val label = dspStatus.activeAppLabel?.uppercase(Locale.US)
                            val scopeText = label ?: "${dspStatus.activeSessionCount} SESSIONS"
                            "${dspStatus.engineName.uppercase(Locale.US)} • $scopeText"
                        }
                        DspEngineStatus.Listening -> "HYBRID DSP • INITIALIZING"
                        is DspEngineStatus.Fallback -> dspStatus.reason.uppercase(Locale.US)
                        DspEngineStatus.Inactive -> "HYBRID DSP STANDBY"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            val desc = stringResource(R.string.master_toggle_desc)
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (isMasterEnabled) colorScheme.primaryContainer else colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    width = 0.75.dp,
                    color = if (isMasterEnabled) colorScheme.primary.copy(alpha = 0.55f) else colorScheme.outlineVariant,
                ),
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.PowerSettingsNew,
                        contentDescription = null,
                        tint = if (isMasterEnabled) colorScheme.onPrimaryContainer else colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (isMasterEnabled) "ON" else "OFF",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isMasterEnabled) colorScheme.onPrimaryContainer else colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Switch(
                        checked = isMasterEnabled,
                        onCheckedChange = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggleMaster(it)
                        },
                        modifier = Modifier
                            .testTag("master_eq_switch")
                            .semantics { contentDescription = desc },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colorScheme.onPrimary,
                            checkedTrackColor = colorScheme.primary,
                        ),
                    )
                }
            }
        }

        // Row 2: Slim Bluetooth A2DP Telemetry Pill
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("bluetooth_status_card"),
            shape = RoundedCornerShape(16.dp),
            color = if (btStatus.isConnected) {
                colorScheme.secondaryContainer.copy(alpha = 0.55f)
            } else {
                colorScheme.surfaceContainerLow
            },
            border = BorderStroke(
                width = 0.75.dp,
                color = if (btStatus.isConnected) {
                    colorScheme.secondary.copy(alpha = 0.5f)
                } else {
                    colorScheme.outlineVariant
                },
            ),
        ) {
            Column(modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (btStatus.isConnected) {
                            Icons.Filled.BluetoothAudio
                        } else {
                            Icons.Filled.BluetoothDisabled
                        },
                        contentDescription = null,
                        tint = if (btStatus.isConnected) colorScheme.secondary else colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(
                                if (btStatus.isConnected) {
                                    colorScheme.secondary.copy(alpha = pulseAlpha)
                                } else {
                                    colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                },
                            ),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (btStatus.isConnected) {
                            btStatus.deviceName ?: stringResource(R.string.bt_connected_title)
                        } else {
                            stringResource(R.string.bt_disconnected_title)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = if (btStatus.isConnected) colorScheme.onSecondaryContainer else colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (btStatus.isConnected) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = colorScheme.secondary.copy(alpha = 0.16f),
                        ) {
                            Text(
                                text = btStatus.connectionType,
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.secondary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = onRefreshBluetooth,
                        modifier = Modifier.testTag("bt_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.bt_rescan_desc),
                            tint = colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                if (btStatus.needsBluetoothPermission) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp, bottom = 4.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colorScheme.surfaceVariant.copy(alpha = 0.6f))
                            .padding(horizontal = 10.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.bt_permission_needed),
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onRequestBtPermission,
                            modifier = Modifier.testTag("bt_permission_button"),
                        ) {
                            Text(
                                text = stringResource(R.string.grant_permission),
                                color = colorScheme.secondary,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Unified Hero Console Card combining the 10-Band Frequency Response Visualizer
 * and the OnePlus Bullets Wireless Z2 + 13mm boAt BassHeads 122 ANC Calibration toggle.
 */
@Composable
fun AcousticHeroCard(
    settings: EqSettings,
    onToggleZ2BoatPreset: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val primaryColor = colorScheme.primary
    val secondaryColor = colorScheme.secondary
    val gridColor = colorScheme.outline.copy(alpha = 0.28f)
    val zeroLineColor = colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    val graphCanvasBg = colorScheme.surfaceContainerLowest

    val presetActive = settings.z2BoatPresetEnabled && settings.isMasterEnabled
    val cardBorder by animateColorAsState(
        targetValue = if (presetActive) colorScheme.primary.copy(alpha = 0.55f) else colorScheme.outlineVariant,
        label = "hero_card_border",
    )

    val sampleSteps = 96
    val precomputedFreqs = remember {
        val minLog = ln(24f)
        val maxLog = ln(20000f)
        FloatArray(sampleSteps + 1) { i ->
            val t = i.toFloat() / sampleSteps.toFloat()
            exp(minLog + t * (maxLog - minLog))
        }
    }
    val linePath = remember { Path() }
    val fillPath = remember { Path() }
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(5f, 5f)) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("frequency_response_card"),
        shape = RoundedCornerShape(22.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(width = 0.75.dp, color = cardBorder),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Top telemetry bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.GraphicEq,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.curve_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colorScheme.onSurface,
                    )
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = null,
                            tint = colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(11.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.curve_limiter_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Recessed AMOLED Frequency Response Display
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(138.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(graphCanvasBg)
                    .border(0.75.dp, colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 22.dp),
                ) {
                    val w = size.width
                    val h = size.height
                    val minLog = ln(24f)
                    val maxLog = ln(20000f)

                    fun freqToX(hz: Float): Float =
                        ((ln(hz) - minLog) / (maxLog - minLog)).coerceIn(0f, 1f) * w

                    fun dbToY(db: Float): Float =
                        h * (0.5f - (db.coerceIn(-15f, 15f) / 30f))

                    if (presetActive) {
                        val x31 = freqToX(31f)
                        val x150 = freqToX(150f)
                        drawRect(
                            color = secondaryColor.copy(alpha = 0.11f),
                            topLeft = Offset(x31, 0f),
                            size = Size(x150 - x31, h),
                        )
                        val x2000 = freqToX(2000f)
                        val x4500 = freqToX(4500f)
                        drawRect(
                            color = primaryColor.copy(alpha = 0.13f),
                            topLeft = Offset(x2000, 0f),
                            size = Size(x4500 - x2000, h),
                        )
                    }

                    listOf(-12f, -6f, 0f, 6f, 12f).forEach { db ->
                        val y = dbToY(db)
                        drawLine(
                            color = if (db == 0f) zeroLineColor else gridColor,
                            start = Offset(0f, y),
                            end = Offset(w, y),
                            strokeWidth = if (db == 0f) 1.5f else 1f,
                            pathEffect = if (db == 0f) null else dashEffect,
                        )
                    }

                    EqConstants.EQ_BANDS.forEach { band ->
                        val x = freqToX(band.centerHz)
                        drawLine(
                            color = gridColor,
                            start = Offset(x, 0f),
                            end = Offset(x, h),
                            strokeWidth = 1f,
                            pathEffect = dashEffect,
                        )
                    }

                    linePath.reset()
                    fillPath.reset()
                    val zeroY = dbToY(0f)

                    for (i in 0..sampleSteps) {
                        val t = i.toFloat() / sampleSteps.toFloat()
                        val db = settings.evaluateResponseAtHz(precomputedFreqs[i])
                        val x = t * w
                        val y = dbToY(db)
                        if (i == 0) {
                            linePath.moveTo(x, y)
                            fillPath.moveTo(x, zeroY)
                            fillPath.lineTo(x, y)
                        } else {
                            linePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }
                    fillPath.lineTo(w, zeroY)
                    fillPath.close()

                    val activeCurveColor = if (settings.isMasterEnabled) primaryColor else zeroLineColor

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                activeCurveColor.copy(alpha = 0.26f),
                                secondaryColor.copy(alpha = 0.06f),
                            ),
                        ),
                    )
                    drawPath(
                        path = linePath,
                        color = activeCurveColor.copy(alpha = 0.32f),
                        style = Stroke(width = 8f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                    drawPath(
                        path = linePath,
                        color = activeCurveColor,
                        style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )

                    EqConstants.EQ_BANDS.forEach { band ->
                        val x = freqToX(band.centerHz)
                        val y = dbToY(settings.evaluateResponseAtHz(band.centerHz))
                        drawCircle(color = graphCanvasBg, radius = 5f, center = Offset(x, y))
                        drawCircle(color = activeCurveColor, radius = 3.2f, center = Offset(x, y))
                    }
                }

                // Subtle bottom frequency axis legend inside the recessed display
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    listOf("31", "125", "500", "2k", "8k", "16k").forEach { label ->
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(12.dp))

            // Integrated OnePlus Z2 + boAt 122 ANC Calibration Toggle Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("z2_boat_preset_card"),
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
                            .background(
                                if (presetActive) {
                                    colorScheme.primary.copy(alpha = 0.18f)
                                } else {
                                    colorScheme.surfaceVariant
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Headphones,
                            contentDescription = null,
                            tint = if (presetActive) colorScheme.primary else colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.preset_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (settings.dolbyModeEnabled) {
                                "Dolby ON • Pre −2.5 dB • 31Hz +1.5 • 4kHz +3.0"
                            } else {
                                "Dolby OFF • Pre −1.0 dB • 31Hz +3.0 • 4kHz +3.0"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (presetActive) colorScheme.primary else colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))
                val desc = stringResource(R.string.preset_toggle_desc)
                Switch(
                    checked = settings.z2BoatPresetEnabled,
                    onCheckedChange = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleZ2BoatPreset(it)
                    },
                    modifier = Modifier
                        .testTag("z2_boat_preset_switch")
                        .semantics { contentDescription = desc },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colorScheme.onPrimary,
                        checkedTrackColor = colorScheme.primary,
                    ),
                )
            }
        }
    }
}

/**
 * 10-Band Tactile Mixer Deck with 120Hz smooth horizontal glide, double-tap-to-zero detent,
 * and a sleek live scroll indicator pill beneath the faders.
 */
@Composable
fun ManualEqRackCard(
    bandGains: List<Float>,
    masterEnabled: Boolean,
    isZ2CalActive: Boolean,
    onBandGainChange: (Int, Float) -> Unit,
    onApplyZ2Preset: () -> Unit,
    onResetFlat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val scrollState = rememberScrollState()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("manual_eq_rack_card"),
        shape = RoundedCornerShape(22.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(top = 14.dp, bottom = 12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.manual_eq_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colorScheme.onSurface,
                    )
                }

                // Compact 1-tap Z2 Cal / Flat chips
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuickActionPill(
                        label = stringResource(R.string.preset_quick_chip),
                        selected = isZ2CalActive,
                        onClick = onApplyZ2Preset,
                        tag = "quick_z2_cal_chip",
                    )
                    QuickActionPill(
                        label = stringResource(R.string.reset_flat),
                        selected = !isZ2CalActive && bandGains.all { abs(it) < 0.05f },
                        onClick = onResetFlat,
                        tag = "reset_flat_button",
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scrollState)
                    .padding(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EqConstants.EQ_BANDS.forEachIndexed { index, spec ->
                    val gain = bandGains.getOrElse(index) { 0f }
                    VerticalEqFader(
                        spec = spec,
                        gainDb = gain,
                        enabled = masterEnabled,
                        onGainChange = { newGain -> onBandGainChange(index, newGain) },
                    )
                }
            }

            // Sleek horizontal scroll position indicator for 20:9 phone screens
            if (scrollState.maxValue > 0) {
                Spacer(modifier = Modifier.height(10.dp))
                val fraction = (scrollState.value.toFloat() / scrollState.maxValue.toFloat()).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 48.dp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(colorScheme.surfaceVariant),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val thumbW = size.width * 0.42f
                        val x = fraction * (size.width - thumbW)
                        drawRoundRect(
                            color = colorScheme.primary.copy(alpha = 0.7f),
                            topLeft = Offset(x, 0f),
                            size = Size(thumbW, size.height),
                            cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .testTag(tag),
        shape = RoundedCornerShape(999.dp),
        color = if (selected) colorScheme.primaryContainer else colorScheme.surfaceVariant.copy(alpha = 0.6f),
        border = BorderStroke(
            0.75.dp,
            if (selected) colorScheme.primary.copy(alpha = 0.5f) else colorScheme.outlineVariant,
        ),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) colorScheme.onPrimaryContainer else colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun VerticalEqFader(
    spec: EqBandSpec,
    gainDb: Float,
    enabled: Boolean,
    onGainChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val currentOnGainChange by rememberUpdatedState(onGainChange)
    var lastSnappedZero by remember { mutableFloatStateOf(gainDb) }

    val animatedGain by animateFloatAsState(
        targetValue = gainDb,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "fader_gain_${spec.index}",
    )

    val primaryColor = colorScheme.primary
    val secondaryColor = colorScheme.secondary
    val grooveColor = colorScheme.surfaceVariant
    val tickColor = colorScheme.outline
    val thumbSurface = colorScheme.onSurface
    val thumbCore = if (!enabled) {
        colorScheme.onSurfaceVariant
    } else if (animatedGain >= 0f) {
        primaryColor
    } else {
        secondaryColor
    }

    val formattedDb = remember(gainDb) {
        val rounded = (gainDb * 2f).roundToInt() / 2f
        if (abs(rounded) < 0.05f) "0.0" else String.format(Locale.US, "%+.1f", rounded)
    }

    Column(
        modifier = modifier.width(50.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = formattedDb,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (abs(gainDb) > 0.1f) FontWeight.Bold else FontWeight.Normal,
            color = if (!enabled) {
                colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
            } else if (gainDb > 0.1f) {
                primaryColor
            } else if (gainDb < -0.1f) {
                secondaryColor
            } else {
                colorScheme.onSurfaceVariant
            },
            maxLines = 1,
        )

        Spacer(modifier = Modifier.height(4.dp))

        Box(
            modifier = Modifier
                .width(48.dp)
                .height(164.dp)
                .testTag("eq_band_slider_${spec.index}")
                .semantics {
                    contentDescription = "${spec.label} band $formattedDb dB"
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    fun yToDb(y: Float, heightPx: Float): Float {
                        val pad = 14.dp.toPx()
                        val usable = (heightPx - pad * 2f).coerceAtLeast(1f)
                        val norm = (1f - ((y - pad) / usable)).coerceIn(0f, 1f)
                        val raw = EqConstants.MIN_GAIN_DB +
                            norm * (EqConstants.MAX_GAIN_DB - EqConstants.MIN_GAIN_DB)
                        val stepped = (raw * 2f).roundToInt() / 2f
                        return if (abs(raw) < 0.35f) 0f else stepped
                    }

                    detectTapGestures(
                        onDoubleTap = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            lastSnappedZero = 0f
                            currentOnGainChange(0f)
                        },
                        onTap = { offset ->
                            val next = yToDb(offset.y, size.height.toFloat())
                            if (next == 0f && lastSnappedZero != 0f) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            lastSnappedZero = next
                            currentOnGainChange(next)
                        },
                    )
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    fun yToDb(y: Float, heightPx: Float): Float {
                        val pad = 14.dp.toPx()
                        val usable = (heightPx - pad * 2f).coerceAtLeast(1f)
                        val norm = (1f - ((y - pad) / usable)).coerceIn(0f, 1f)
                        val raw = EqConstants.MIN_GAIN_DB +
                            norm * (EqConstants.MAX_GAIN_DB - EqConstants.MIN_GAIN_DB)
                        val stepped = (raw * 2f).roundToInt() / 2f
                        return if (abs(raw) < 0.4f) 0f else stepped
                    }

                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        val next = yToDb(change.position.y, size.height.toFloat())
                        if (next == 0f && lastSnappedZero != 0f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        lastSnappedZero = next
                        currentOnGainChange(next)
                    }
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val pad = 14.dp.toPx()
                val trackTop = pad
                val trackBottom = size.height - pad
                val trackHeight = (trackBottom - trackTop).coerceAtLeast(1f)
                val centerX = size.width / 2f
                val centerY = trackTop + trackHeight / 2f
                val trackWidth = 5.5.dp.toPx()

                for (step in -2..2) {
                    val ty = centerY - (step / 2f) * (trackHeight / 2f)
                    val tickLen = if (step == 0) 8.dp.toPx() else 4.dp.toPx()
                    val strokeW = if (step == 0) 1.75.dp.toPx() else 1.dp.toPx()
                    val c = if (step == 0) tickColor.copy(alpha = 0.85f) else tickColor.copy(alpha = 0.35f)
                    drawLine(
                        color = c,
                        start = Offset(centerX - trackWidth / 2f - 4.dp.toPx() - tickLen, ty),
                        end = Offset(centerX - trackWidth / 2f - 4.dp.toPx(), ty),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = c,
                        start = Offset(centerX + trackWidth / 2f + 4.dp.toPx(), ty),
                        end = Offset(centerX + trackWidth / 2f + 4.dp.toPx() + tickLen, ty),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round,
                    )
                }

                drawRoundRect(
                    color = grooveColor,
                    topLeft = Offset(centerX - trackWidth / 2f, trackTop),
                    size = Size(trackWidth, trackHeight),
                    cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f),
                )

                val norm = ((animatedGain - EqConstants.MIN_GAIN_DB) /
                    (EqConstants.MAX_GAIN_DB - EqConstants.MIN_GAIN_DB)).coerceIn(0f, 1f)
                val thumbY = trackBottom - norm * trackHeight
                val fillTop = minOf(centerY, thumbY)
                val fillHeight = abs(thumbY - centerY)

                if (fillHeight > 1f) {
                    drawRoundRect(
                        color = thumbCore.copy(alpha = if (enabled) 0.92f else 0.35f),
                        topLeft = Offset(centerX - trackWidth / 2f, fillTop),
                        size = Size(trackWidth, fillHeight),
                        cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f),
                    )
                }

                val capW = 22.dp.toPx()
                val capH = 13.dp.toPx()
                drawRoundRect(
                    color = thumbSurface.copy(alpha = if (enabled) 1f else 0.45f),
                    topLeft = Offset(centerX - capW / 2f, thumbY - capH / 2f),
                    size = Size(capW, capH),
                    cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                )

                drawLine(
                    color = thumbCore,
                    start = Offset(centerX - capW / 3f, thumbY),
                    end = Offset(centerX + capW / 3f, thumbY),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = spec.label,
            style = MaterialTheme.typography.labelSmall,
            color = colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/**
 * Compact Output & Headroom Stage (Pre-Amp Gain + Bass Boost).
 */
@Composable
fun OutputStageCard(
    preAmpGainDb: Float,
    dolbyModeEnabled: Boolean,
    bassBoostEnabled: Boolean,
    masterEnabled: Boolean,
    onPreAmpChange: (Float) -> Unit,
    onBassBoostToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val preAmpDisplay = remember(preAmpGainDb) {
        val rounded = (preAmpGainDb * 2f).roundToInt() / 2f
        if (abs(rounded) < 0.05f) "0.0 dB" else String.format(Locale.US, "%+.1f dB", rounded)
    }

    val preAmpAccent = when {
        preAmpGainDb > 2.5f -> colorScheme.tertiary
        preAmpGainDb < -0.1f -> colorScheme.secondary
        else -> colorScheme.primary
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("output_stage_card"),
        shape = RoundedCornerShape(22.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.preamp_label),
                        style = MaterialTheme.typography.titleSmall,
                        color = colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.preamp_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = preAmpAccent.copy(alpha = 0.16f),
                ) {
                    Text(
                        text = preAmpDisplay,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = preAmpAccent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            Slider(
                value = preAmpGainDb,
                onValueChange = { raw ->
                    val stepped = (raw * 2f).roundToInt() / 2f
                    onPreAmpChange(stepped)
                },
                valueRange = EqConstants.MIN_PREAMP_DB..EqConstants.MAX_PREAMP_DB,
                enabled = masterEnabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("preamp_gain_slider"),
                colors = SliderDefaults.colors(
                    thumbColor = preAmpAccent,
                    activeTrackColor = preAmpAccent,
                    inactiveTrackColor = colorScheme.surfaceVariant,
                ),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("-12 dB", style = MaterialTheme.typography.labelSmall, color = colorScheme.onSurfaceVariant)
                Text(
                    text = if (dolbyModeEnabled) "−2.5 dB (Dolby ON)" else "−1.0 dB (Dolby OFF)",
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.secondary,
                )
                Text("+12 dB", style = MaterialTheme.typography.labelSmall, color = colorScheme.onSurfaceVariant)
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(10.dp))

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
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (bassBoostEnabled && masterEnabled) {
                                    colorScheme.tertiary.copy(alpha = 0.18f)
                                } else {
                                    colorScheme.surfaceVariant
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Speaker,
                            contentDescription = null,
                            tint = if (bassBoostEnabled && masterEnabled) {
                                colorScheme.tertiary
                            } else {
                                colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.bass_boost_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.bass_boost_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))
                val desc = stringResource(R.string.bass_boost_toggle_desc)
                Switch(
                    checked = bassBoostEnabled,
                    onCheckedChange = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onBassBoostToggle(it)
                    },
                    enabled = masterEnabled,
                    modifier = Modifier
                        .testTag("bass_boost_switch")
                        .semantics { contentDescription = desc },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colorScheme.onTertiary,
                        checkedTrackColor = colorScheme.tertiary,
                    ),
                )
            }
        }
    }
}

/**
 * Compact OxygenOS System & Quick Controls Dock:
 * Foreground Service control, 1-tap Pin Quick Settings Tile, and Battery Unrestricted status.
 */
@Composable
fun BackgroundServiceCard(
    isServiceRunning: Boolean,
    needsNotificationPermission: Boolean,
    isBatteryUnrestricted: Boolean,
    canPinQuickTile: Boolean,
    onToggleService: () -> Unit,
    onPinQuickTile: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("background_service_card"),
        shape = RoundedCornerShape(22.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(
            0.75.dp,
            if (isServiceRunning) colorScheme.secondary.copy(alpha = 0.45f) else colorScheme.outlineVariant,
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
                    Icon(
                        imageVector = Icons.Filled.NotificationsActive,
                        contentDescription = null,
                        tint = if (isServiceRunning) colorScheme.secondary else colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.service_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = colorScheme.onSurface,
                        )
                        Text(
                            text = if (isServiceRunning) {
                                stringResource(R.string.service_running)
                            } else {
                                stringResource(R.string.service_stopped)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                FilledTonalButton(
                    onClick = onToggleService,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("service_toggle_button"),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (isServiceRunning) {
                            colorScheme.primaryContainer
                        } else {
                            colorScheme.secondaryContainer
                        },
                        contentColor = if (isServiceRunning) {
                            colorScheme.onPrimaryContainer
                        } else {
                            colorScheme.onSecondaryContainer
                        },
                    ),
                ) {
                    Text(
                        text = if (isServiceRunning) {
                            stringResource(R.string.service_action_stop)
                        } else {
                            stringResource(R.string.service_action_start)
                        },
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Side-by-side OnePlus 9R Quick Action Pills (Pin Quick Tile + Battery Unrestricted)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (canPinQuickTile) {
                    FilledTonalButton(
                        onClick = onPinQuickTile,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pin_quick_tile_button"),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colorScheme.surfaceVariant.copy(alpha = 0.75f),
                            contentColor = colorScheme.onSurface,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DashboardCustomize,
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.add_quick_tile_button),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                FilledTonalButton(
                    onClick = onOpenBatterySettings,
                    enabled = !isBatteryUnrestricted,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("battery_settings_button"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                        contentColor = colorScheme.onTertiaryContainer,
                        disabledContainerColor = colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        disabledContentColor = colorScheme.onSecondaryContainer,
                    ),
                ) {
                    Icon(
                        imageVector = if (isBatteryUnrestricted) {
                            Icons.Filled.BatteryChargingFull
                        } else {
                            Icons.Filled.BatteryAlert
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isBatteryUnrestricted) {
                            stringResource(R.string.battery_unrestricted_ok)
                        } else {
                            stringResource(R.string.battery_fix_button)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (needsNotificationPermission) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.notif_permission_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onRequestNotificationPermission,
                        modifier = Modifier.testTag("notification_permission_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.grant_permission),
                            color = colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}
