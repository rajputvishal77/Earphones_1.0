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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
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

@Composable
fun ConsoleHeader(
    isMasterEnabled: Boolean,
    onToggleMaster: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val ledColor by animateColorAsState(
        targetValue = if (isMasterEnabled) colorScheme.primary else colorScheme.outline,
        label = "master_led_color",
    )

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(ledColor),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    color = colorScheme.onBackground,
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.app_subtitle),
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.onSurfaceVariant,
            )
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (isMasterEnabled) colorScheme.primaryContainer else colorScheme.surfaceContainerLow,
            border = BorderStroke(
                width = 1.dp,
                color = if (isMasterEnabled) {
                    colorScheme.primary.copy(alpha = 0.6f)
                } else {
                    colorScheme.outlineVariant
                },
            ),
        ) {
            Row(
                modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.PowerSettingsNew,
                    contentDescription = null,
                    tint = if (isMasterEnabled) {
                        colorScheme.onPrimaryContainer
                    } else {
                        colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isMasterEnabled) {
                        stringResource(R.string.master_eq_active)
                    } else {
                        stringResource(R.string.master_eq_bypassed)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isMasterEnabled) {
                        colorScheme.onPrimaryContainer
                    } else {
                        colorScheme.onSurfaceVariant
                    },
                )
                Spacer(modifier = Modifier.width(8.dp))
                val desc = stringResource(R.string.master_toggle_desc)
                Switch(
                    checked = isMasterEnabled,
                    onCheckedChange = onToggleMaster,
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
}

@Composable
fun BluetoothStatusCard(
    status: BluetoothAudioStatus,
    onRefresh: () -> Unit,
    onRequestBtPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    // Only tick the pulse animation while a Bluetooth A2DP device is actively connected (saves idle GPU/CPU)
    val pulseAlpha = if (status.isConnected) {
        val infiniteTransition = rememberInfiniteTransition(label = "bt_pulse")
        val animated by infiniteTransition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(1200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "bt_pulse_alpha",
        )
        animated
    } else {
        0.5f
    }

    val borderColor by animateColorAsState(
        targetValue = if (status.isConnected) {
            colorScheme.secondary.copy(alpha = 0.65f)
        } else {
            colorScheme.outlineVariant
        },
        label = "bt_border_color",
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("bluetooth_status_card"),
        shape = RoundedCornerShape(18.dp),
        color = if (status.isConnected) {
            colorScheme.secondaryContainer.copy(alpha = 0.55f)
        } else {
            colorScheme.surfaceContainerLow
        },
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            if (status.isConnected) {
                                colorScheme.secondary.copy(alpha = 0.18f)
                            } else {
                                colorScheme.surfaceVariant
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (status.isConnected) {
                            Icons.Filled.BluetoothAudio
                        } else {
                            Icons.Filled.BluetoothDisabled
                        },
                        contentDescription = null,
                        tint = if (status.isConnected) {
                            colorScheme.secondary
                        } else {
                            colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(22.dp),
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    if (status.isConnected) {
                                        colorScheme.secondary.copy(alpha = pulseAlpha)
                                    } else {
                                        colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                    },
                                ),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (status.isConnected) {
                                stringResource(R.string.bt_connected_title)
                            } else {
                                stringResource(R.string.bt_disconnected_title)
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = if (status.isConnected) {
                                colorScheme.onSecondaryContainer
                            } else {
                                colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (status.isConnected) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = colorScheme.secondary.copy(alpha = 0.18f),
                            ) {
                                Text(
                                    text = status.connectionType,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colorScheme.secondary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (status.isConnected) {
                            status.deviceName ?: "Bluetooth Audio Output"
                        } else {
                            stringResource(R.string.bt_disconnected_subtitle)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.testTag("bt_refresh_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.bt_rescan_desc),
                        tint = colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (status.needsBluetoothPermission) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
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

@Composable
fun FrequencyResponseCard(
    settings: EqSettings,
    dspStatus: DspEngineStatus,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val primaryColor = colorScheme.primary
    val secondaryColor = colorScheme.secondary
    val tertiaryColor = colorScheme.tertiary
    val gridColor = colorScheme.outline.copy(alpha = 0.32f)
    val zeroLineColor = colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val graphCanvasBg = colorScheme.surfaceContainerLowest

    val dspBadgeText = when (dspStatus) {
        is DspEngineStatus.Active -> "${dspStatus.engineName} • Session ${dspStatus.sessionId}"
        is DspEngineStatus.Fallback -> dspStatus.reason
        DspEngineStatus.Inactive -> "Session 0 Standby"
    }

    val dspBadgeColor = when (dspStatus) {
        is DspEngineStatus.Active -> secondaryColor
        is DspEngineStatus.Fallback -> tertiaryColor
        DspEngineStatus.Inactive -> colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("frequency_response_card"),
        shape = RoundedCornerShape(20.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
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
                        modifier = Modifier.size(18.dp),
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
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = null,
                            tint = colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(12.dp),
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

            Spacer(modifier = Modifier.height(12.dp))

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
            val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f)) }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(152.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(graphCanvasBg)
                    .border(
                        width = 1.dp,
                        color = colorScheme.outlineVariant,
                        shape = RoundedCornerShape(14.dp),
                    ),
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp, vertical = 12.dp),
                ) {
                    val w = size.width
                    val h = size.height
                    val minLog = ln(24f)
                    val maxLog = ln(20000f)

                    fun freqToX(hz: Float): Float {
                        val norm = ((ln(hz) - minLog) / (maxLog - minLog)).coerceIn(0f, 1f)
                        return norm * w
                    }

                    fun dbToY(db: Float): Float {
                        val clamped = db.coerceIn(-15f, 15f)
                        return h * (0.5f - (clamped / 30f))
                    }

                    // Highlight sub-bass cut (31-125 Hz) and vocal presence (2-4 kHz) zones when Z2+boAt active
                    if (settings.isMasterEnabled && settings.z2BoatPresetEnabled) {
                        val x31 = freqToX(31f)
                        val x150 = freqToX(150f)
                        drawRect(
                            color = secondaryColor.copy(alpha = 0.12f),
                            topLeft = Offset(x31, 0f),
                            size = Size(x150 - x31, h),
                        )

                        val x2000 = freqToX(2000f)
                        val x4500 = freqToX(4500f)
                        drawRect(
                            color = primaryColor.copy(alpha = 0.14f),
                            topLeft = Offset(x2000, 0f),
                            size = Size(x4500 - x2000, h),
                        )
                    }

                    // Horizontal dB grid lines (+12, +6, 0, -6, -12)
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

                    // Vertical frequency gridlines for all 10 ISO bands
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

                    // Reuse pre-allocated Paths with precomputed frequencies (zero per-frame allocations)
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
                                activeCurveColor.copy(alpha = 0.28f),
                                secondaryColor.copy(alpha = 0.08f),
                            ),
                        ),
                    )

                    drawPath(
                        path = linePath,
                        color = activeCurveColor.copy(alpha = 0.35f),
                        style = Stroke(
                            width = 9f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )

                    drawPath(
                        path = linePath,
                        color = activeCurveColor,
                        style = Stroke(
                            width = 3.5f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )

                    // 10-band anchor nodes
                    EqConstants.EQ_BANDS.forEach { band ->
                        val x = freqToX(band.centerHz)
                        val y = dbToY(settings.evaluateResponseAtHz(band.centerHz))
                        drawCircle(
                            color = graphCanvasBg,
                            radius = 5.5f,
                            center = Offset(x, y),
                        )
                        drawCircle(
                            color = activeCurveColor,
                            radius = 3.5f,
                            center = Offset(x, y),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(dspBadgeColor),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = dspBadgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Text(
                    text = "31 Hz – 16 kHz",
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                )
            }
        }
    }
}

@Composable
fun Z2BoatCalibrationCard(
    enabled: Boolean,
    masterEnabled: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val active = enabled && masterEnabled
    val borderColor by animateColorAsState(
        targetValue = if (active) colorScheme.primary else colorScheme.outlineVariant,
        label = "preset_border",
    )

    val containerColor by animateColorAsState(
        targetValue = if (active) {
            colorScheme.primaryContainer.copy(alpha = 0.65f)
        } else {
            colorScheme.surfaceContainerLow
        },
        label = "preset_bg",
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("z2_boat_preset_card"),
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        border = BorderStroke(width = if (active) 1.5.dp else 1.dp, color = borderColor),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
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
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (active) {
                                    colorScheme.primary.copy(alpha = 0.2f)
                                } else {
                                    colorScheme.surfaceVariant
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Headphones,
                            contentDescription = null,
                            tint = if (active) colorScheme.primary else colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column {
                        Text(
                            text = stringResource(R.string.preset_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (active) colorScheme.onPrimaryContainer else colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.preset_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (active) {
                                colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            } else {
                                colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))
                val desc = stringResource(R.string.preset_toggle_desc)
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggle,
                    modifier = Modifier
                        .testTag("z2_boat_preset_switch")
                        .semantics { contentDescription = desc },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colorScheme.onPrimary,
                        checkedTrackColor = colorScheme.primary,
                    ),
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AcousticSpecChip(
                    label = stringResource(R.string.preset_chip_preamp),
                    accentColor = colorScheme.tertiary,
                    highlighted = active,
                    modifier = Modifier.weight(1f),
                )
                AcousticSpecChip(
                    label = stringResource(R.string.preset_chip_bass),
                    accentColor = colorScheme.secondary,
                    highlighted = active,
                    modifier = Modifier.weight(1f),
                )
                AcousticSpecChip(
                    label = stringResource(R.string.preset_chip_vocals),
                    accentColor = colorScheme.primary,
                    highlighted = active,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun AcousticSpecChip(
    label: String,
    accentColor: Color,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = if (highlighted) {
            accentColor.copy(alpha = 0.14f)
        } else {
            colorScheme.surfaceVariant.copy(alpha = 0.6f)
        },
        border = BorderStroke(
            1.dp,
            if (highlighted) accentColor.copy(alpha = 0.45f) else colorScheme.outlineVariant,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = if (highlighted) accentColor else colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ManualEqRackCard(
    bandGains: List<Float>,
    masterEnabled: Boolean,
    onBandGainChange: (Int, Float) -> Unit,
    onResetFlat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val scrollState = rememberScrollState()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("manual_eq_rack_card"),
        shape = RoundedCornerShape(20.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.manual_eq_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                TextButton(
                    onClick = onResetFlat,
                    modifier = Modifier.testTag("reset_flat_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.reset_flat),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scrollState),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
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
        }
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
        modifier = modifier.width(52.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = formattedDb,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (abs(gainDb) > 0.1f) FontWeight.Bold else FontWeight.Normal,
            color = if (!enabled) {
                colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            } else if (gainDb > 0.1f) {
                primaryColor
            } else if (gainDb < -0.1f) {
                secondaryColor
            } else {
                colorScheme.onSurfaceVariant
            },
            maxLines = 1,
        )

        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .width(48.dp)
                .height(176.dp)
                .testTag("eq_band_slider_${spec.index}")
                .semantics {
                    contentDescription = "${spec.label} band $formattedDb dB"
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    fun yToDb(y: Float, heightPx: Float): Float {
                        val pad = 16.dp.toPx()
                        val usable = (heightPx - pad * 2f).coerceAtLeast(1f)
                        val norm = (1f - ((y - pad) / usable)).coerceIn(0f, 1f)
                        val raw = EqConstants.MIN_GAIN_DB +
                            norm * (EqConstants.MAX_GAIN_DB - EqConstants.MIN_GAIN_DB)
                        val stepped = (raw * 2f).roundToInt() / 2f
                        return if (abs(stepped) <= 0.5f && abs(raw) < 0.35f) 0f else stepped
                    }

                    detectTapGestures { offset ->
                        val next = yToDb(offset.y, size.height.toFloat())
                        if (next == 0f && lastSnappedZero != 0f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        lastSnappedZero = next
                        currentOnGainChange(next)
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    fun yToDb(y: Float, heightPx: Float): Float {
                        val pad = 16.dp.toPx()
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
                val pad = 16.dp.toPx()
                val trackTop = pad
                val trackBottom = size.height - pad
                val trackHeight = (trackBottom - trackTop).coerceAtLeast(1f)
                val centerX = size.width / 2f
                val centerY = trackTop + trackHeight / 2f
                val trackWidth = 6.dp.toPx()

                for (step in -2..2) {
                    val ty = centerY - (step / 2f) * (trackHeight / 2f)
                    val tickLen = if (step == 0) 9.dp.toPx() else 5.dp.toPx()
                    val strokeW = if (step == 0) 2.dp.toPx() else 1.dp.toPx()
                    drawLine(
                        color = if (step == 0) tickColor.copy(alpha = 0.85f) else tickColor.copy(alpha = 0.4f),
                        start = Offset(centerX - trackWidth / 2f - 4.dp.toPx() - tickLen, ty),
                        end = Offset(centerX - trackWidth / 2f - 4.dp.toPx(), ty),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = if (step == 0) tickColor.copy(alpha = 0.85f) else tickColor.copy(alpha = 0.4f),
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
                        color = thumbCore.copy(alpha = if (enabled) 0.9f else 0.35f),
                        topLeft = Offset(centerX - trackWidth / 2f, fillTop),
                        size = Size(trackWidth, fillHeight),
                        cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f),
                    )
                }

                val capW = 24.dp.toPx()
                val capH = 14.dp.toPx()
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

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = spec.label,
            style = MaterialTheme.typography.labelSmall,
            color = colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
fun OutputStageCard(
    preAmpGainDb: Float,
    bassBoostEnabled: Boolean,
    masterEnabled: Boolean,
    onPreAmpChange: (Float) -> Unit,
    onBassBoostToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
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
        shape = RoundedCornerShape(20.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.output_stage_title),
                style = MaterialTheme.typography.titleSmall,
                color = colorScheme.onSurface,
            )

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.preamp_label),
                        style = MaterialTheme.typography.bodyLarge,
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

            Spacer(modifier = Modifier.height(4.dp))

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
                Text("-3.0 dB (Z2)", style = MaterialTheme.typography.labelSmall, color = colorScheme.secondary)
                Text("+12 dB", style = MaterialTheme.typography.labelSmall, color = colorScheme.onSurfaceVariant)
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(14.dp))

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
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (bassBoostEnabled && masterEnabled) {
                                    colorScheme.tertiary.copy(alpha = 0.2f)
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
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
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
                    onCheckedChange = onBassBoostToggle,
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

@Composable
fun BackgroundServiceCard(
    isServiceRunning: Boolean,
    needsNotificationPermission: Boolean,
    canPinQuickTile: Boolean,
    onToggleService: () -> Unit,
    onPinQuickTile: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("background_service_card"),
        shape = RoundedCornerShape(18.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (isServiceRunning) {
                colorScheme.secondary.copy(alpha = 0.45f)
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.NotificationsActive,
                        contentDescription = null,
                        tint = if (isServiceRunning) {
                            colorScheme.secondary
                        } else {
                            colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp),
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

                Spacer(modifier = Modifier.width(10.dp))

                FilledTonalButton(
                    onClick = onToggleService,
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
            HorizontalDivider(color = colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.quick_tile_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (canPinQuickTile) {
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(
                        onClick = onPinQuickTile,
                        modifier = Modifier.testTag("pin_quick_tile_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.add_quick_tile_button),
                            color = colorScheme.primary,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }

            if (needsNotificationPermission) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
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
