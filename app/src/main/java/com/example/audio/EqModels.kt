package com.example.audio

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

data class EqBandSpec(
    val index: Int,
    val label: String,
    val centerHz: Float,
    val cutoffHz: Float,
)

object EqConstants {
    const val MIN_GAIN_DB = -12f
    const val MAX_GAIN_DB = 12f
    const val MIN_PREAMP_DB = -12f
    const val MAX_PREAMP_DB = 12f

    // Dolby Atmos Mode ON (Default): -2.5 dB headroom to prevent clipping when Dolby boosts volume/bass
    const val DOLBY_ON_PREAMP_DB = -2.5f

    // Dolby Atmos Mode OFF: -1.0 dB for fuller output without Dolby's boost
    const val DOLBY_OFF_PREAMP_DB = -1.0f

    // Default Pre-Amp aliases Dolby ON (default mode)
    const val DEFAULT_Z2_BOAT_PREAMP_DB = DOLBY_ON_PREAMP_DB
    const val LIMITER_THRESHOLD_DB = -1.0f

    // Optional Bass Boost low-shelf (applied in DynamicsProcessing Pre-EQ)
    const val BASS_BOOST_62HZ_DB = 4.0f
    const val BASS_BOOST_125HZ_DB = 2.0f

    // 10-band ISO-octave EQ specification (31 Hz to 16 kHz)
    val EQ_BANDS: List<EqBandSpec> = listOf(
        EqBandSpec(index = 0, label = "31 Hz", centerHz = 31f, cutoffHz = 44f),
        EqBandSpec(index = 1, label = "62 Hz", centerHz = 62f, cutoffHz = 88f),
        EqBandSpec(index = 2, label = "125 Hz", centerHz = 125f, cutoffHz = 177f),
        EqBandSpec(index = 3, label = "250 Hz", centerHz = 250f, cutoffHz = 354f),
        EqBandSpec(index = 4, label = "500 Hz", centerHz = 500f, cutoffHz = 707f),
        EqBandSpec(index = 5, label = "1 kHz", centerHz = 1000f, cutoffHz = 1414f),
        EqBandSpec(index = 6, label = "2 kHz", centerHz = 2000f, cutoffHz = 2828f),
        EqBandSpec(index = 7, label = "4 kHz", centerHz = 4000f, cutoffHz = 5657f),
        EqBandSpec(index = 8, label = "8 kHz", centerHz = 8000f, cutoffHz = 11314f),
        EqBandSpec(index = 9, label = "16 kHz", centerHz = 16000f, cutoffHz = 20000f),
    )

    // Dolby Mode ON (Default): Dolby-balanced Z2-to-boAt 122 ANC 10-band curve
    val DOLBY_ON_BAND_GAINS: List<Float> = listOf(
        1.5f,  // 31 Hz
        -1.5f, // 62 Hz
        -2.5f, // 125 Hz
        -1.0f, // 250 Hz
        0.0f,  // 500 Hz
        1.0f,  // 1 kHz
        2.5f,  // 2 kHz
        3.0f,  // 4 kHz
        1.0f,  // 8 kHz
        0.0f,  // 16 kHz
    )

    // Dolby Mode OFF: Fuller bass-compensated Z2-to-boAt 122 ANC 10-band curve
    val DOLBY_OFF_BAND_GAINS: List<Float> = listOf(
        3.0f,  // 31 Hz
        0.5f,  // 62 Hz
        -2.0f, // 125 Hz
        -1.0f, // 250 Hz
        0.0f,  // 500 Hz
        1.0f,  // 1 kHz
        2.5f,  // 2 kHz
        3.0f,  // 4 kHz
        1.5f,  // 8 kHz
        0.5f,  // 16 kHz
    )

    // Backwards-compatible alias for default Z2-to-boAt calibration curve
    val Z2_BOAT_CALIBRATION_GAINS: List<Float> = DOLBY_ON_BAND_GAINS

    val FLAT_BAND_GAINS: List<Float> = List(EQ_BANDS.size) { 0.0f }

    // 3-band Pre-EQ cutoffs reserved for optional Bass Boost shelf
    val BASS_BOOST_PRE_EQ_CUTOFFS_HZ: FloatArray = floatArrayOf(
        80f,
        160f,
        20000f,
    )

    fun presetGainsForDolbyMode(dolbyModeEnabled: Boolean): List<Float> {
        return if (dolbyModeEnabled) DOLBY_ON_BAND_GAINS else DOLBY_OFF_BAND_GAINS
    }

    fun presetPreAmpForDolbyMode(dolbyModeEnabled: Boolean): Float {
        return if (dolbyModeEnabled) DOLBY_ON_PREAMP_DB else DOLBY_OFF_PREAMP_DB
    }
}

data class EqSettings(
    val isMasterEnabled: Boolean = true,
    val dolbyModeEnabled: Boolean = true,
    val z2BoatPresetEnabled: Boolean = true,
    val bandGains: List<Float> = EqConstants.DOLBY_ON_BAND_GAINS,
    val preAmpGainDb: Float = EqConstants.DOLBY_ON_PREAMP_DB,
    val bassBoostEnabled: Boolean = false,
) {
    fun matchesZ2BoatCalibration(): Boolean {
        val targetPreAmp = EqConstants.presetPreAmpForDolbyMode(dolbyModeEnabled)
        val targetBands = EqConstants.presetGainsForDolbyMode(dolbyModeEnabled)
        if (abs(preAmpGainDb - targetPreAmp) > 0.05f) return false
        if (bandGains.size != targetBands.size) return false
        return bandGains.indices.all { idx ->
            abs(bandGains[idx] - targetBands[idx]) <= 0.05f
        }
    }

    fun computeBassBoostPreEqGains(): FloatArray {
        return if (bassBoostEnabled) {
            floatArrayOf(
                EqConstants.BASS_BOOST_62HZ_DB,
                EqConstants.BASS_BOOST_125HZ_DB,
                0.0f,
            )
        } else {
            floatArrayOf(0.0f, 0.0f, 0.0f)
        }
    }

    fun evaluateResponseAtHz(freqHz: Float): Float {
        if (!isMasterEnabled) return 0f

        val logF = ln(freqHz.coerceAtLeast(20f))
        var totalDb = preAmpGainDb * 0.25f

        if (bassBoostEnabled) {
            val bassCenter = ln(62f)
            val bassDist = (logF - bassCenter) / 0.65f
            totalDb += EqConstants.BASS_BOOST_62HZ_DB * exp(-bassDist * bassDist)
        }

        EqConstants.EQ_BANDS.forEachIndexed { index, band ->
            val gain = bandGains.getOrElse(index) { 0f }
            if (gain != 0f) {
                val centerLog = ln(band.centerHz)
                val dist = (logF - centerLog) / 0.44f
                totalDb += gain * exp(-dist * dist)
            }
        }

        return totalDb.coerceIn(-15f, 15f)
    }
}

data class BluetoothAudioStatus(
    val isConnected: Boolean = false,
    val deviceName: String? = null,
    val connectionType: String = "A2DP",
    val needsBluetoothPermission: Boolean = false,
)

sealed interface DspEngineStatus {
    data object Inactive : DspEngineStatus
    data object Listening : DspEngineStatus
    data class Active(
        val engineName: String,
        val activeSessionCount: Int,
        val activeAppLabel: String? = null,
    ) : DspEngineStatus
    data class Fallback(val reason: String) : DspEngineStatus
}
