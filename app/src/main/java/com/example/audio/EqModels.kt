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

    // Hardware calibration defaults for OnePlus Bullets Wireless Z2 (32-ohm amp)
    // driving lower-impedance 13mm boAt BassHeads 122 ANC drivers
    const val DEFAULT_Z2_BOAT_PREAMP_DB = -3.0f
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

    // Exact calibration curve for OnePlus Bullets Wireless Z2 + 13mm boAt BassHeads 122 ANC drivers
    val Z2_BOAT_CALIBRATION_GAINS: List<Float> = listOf(
        -4.0f, // 31 Hz
        -5.5f, // 62 Hz
        -4.0f, // 125 Hz
        -1.5f, // 250 Hz
        0.0f,  // 500 Hz
        1.5f,  // 1 kHz
        3.0f,  // 2 kHz
        3.5f,  // 4 kHz
        1.0f,  // 8 kHz
        0.0f,  // 16 kHz
    )

    val FLAT_BAND_GAINS: List<Float> = List(EQ_BANDS.size) { 0.0f }

    // 3-band Pre-EQ cutoffs reserved for optional Bass Boost shelf
    val BASS_BOOST_PRE_EQ_CUTOFFS_HZ: FloatArray = floatArrayOf(
        80f,
        160f,
        20000f,
    )
}

data class EqSettings(
    val isMasterEnabled: Boolean = true,
    val z2BoatPresetEnabled: Boolean = true,
    val bandGains: List<Float> = EqConstants.Z2_BOAT_CALIBRATION_GAINS,
    val preAmpGainDb: Float = EqConstants.DEFAULT_Z2_BOAT_PREAMP_DB,
    val bassBoostEnabled: Boolean = false,
) {
    /**
     * Checks whether the current band gains and Pre-Amp match the exact
     * OnePlus Bullets Wireless Z2 + boAt BassHeads 122 ANC calibration.
     */
    fun matchesZ2BoatCalibration(): Boolean {
        if (abs(preAmpGainDb - EqConstants.DEFAULT_Z2_BOAT_PREAMP_DB) > 0.05f) return false
        if (bandGains.size != EqConstants.Z2_BOAT_CALIBRATION_GAINS.size) return false
        return bandGains.indices.all { idx ->
            abs(bandGains[idx] - EqConstants.Z2_BOAT_CALIBRATION_GAINS[idx]) <= 0.05f
        }
    }

    /**
     * Computes Pre-EQ shelf gains when Bass Boost is enabled.
     */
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

    /**
     * Evaluates a smooth continuous frequency response curve (dB) at [freqHz]
     * for real-time visualization of the active 10-band DSP chain.
     */
    fun evaluateResponseAtHz(freqHz: Float): Float {
        if (!isMasterEnabled) return 0f

        val logF = ln(freqHz.coerceAtLeast(20f))
        var totalDb = preAmpGainDb * 0.25f

        if (bassBoostEnabled) {
            val bassCenter = ln(62f)
            val bassDist = (logF - bassCenter) / 0.65f
            totalDb += EqConstants.BASS_BOOST_62HZ_DB * exp(-bassDist * bassDist)
        }

        // Smooth octave-width Gaussian interpolation across the 10 ISO bands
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
    data class Active(val engineName: String, val sessionId: Int = 0) : DspEngineStatus
    data class Fallback(val reason: String) : DspEngineStatus
}
