package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.AudioService
import com.example.audio.BluetoothAudioStatus
import com.example.audio.DspEngineStatus
import com.example.audio.EqRepository
import com.example.audio.EqSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class EqUiState(
    val settings: EqSettings = EqSettings(),
    val bluetoothStatus: BluetoothAudioStatus = BluetoothAudioStatus(),
    val isServiceRunning: Boolean = false,
    val dspStatus: DspEngineStatus = DspEngineStatus.Inactive,
)

class EqViewModel(application: Application) : AndroidViewModel(application) {

    init {
        EqRepository.acquireBluetoothMonitor(application)
    }

    val uiState: StateFlow<EqUiState> = combine(
        EqRepository.settings,
        EqRepository.bluetoothStatus,
        EqRepository.isServiceRunning,
        EqRepository.dspStatus,
    ) { settings, btStatus, serviceRunning, dspStatus ->
        EqUiState(
            settings = settings,
            bluetoothStatus = btStatus,
            isServiceRunning = serviceRunning,
            dspStatus = dspStatus,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = EqUiState(
            settings = EqRepository.settings.value,
            bluetoothStatus = EqRepository.bluetoothStatus.value,
            isServiceRunning = EqRepository.isServiceRunning.value,
            dspStatus = EqRepository.dspStatus.value,
        ),
    )

    fun toggleMasterEnabled(enabled: Boolean) {
        EqRepository.setMasterEnabled(enabled)
        if (enabled && !EqRepository.isServiceRunning.value) {
            AudioService.start(getApplication())
        }
    }

    fun toggleDolbyMode(enabled: Boolean) {
        EqRepository.setDolbyMode(enabled)
        ensureServiceActiveIfMasterOn()
    }

    fun toggleZ2BoatPreset(enabled: Boolean) {
        EqRepository.setZ2BoatPreset(enabled)
        ensureServiceActiveIfMasterOn()
    }

    fun setBandGain(bandIndex: Int, gainDb: Float) {
        EqRepository.setBandGain(bandIndex, gainDb)
        ensureServiceActiveIfMasterOn()
    }

    fun setPreAmpGain(gainDb: Float) {
        EqRepository.setPreAmpGain(gainDb)
        ensureServiceActiveIfMasterOn()
    }

    fun toggleBassBoost(enabled: Boolean) {
        EqRepository.setBassBoostEnabled(enabled)
        ensureServiceActiveIfMasterOn()
    }

    fun resetFlat() {
        EqRepository.resetFlat()
    }

    fun startAudioService() {
        AudioService.start(getApplication())
    }

    fun stopAudioService() {
        AudioService.stop(getApplication())
    }

    fun refreshBluetoothStatus() {
        EqRepository.refreshBluetoothStatus()
    }

    private fun ensureServiceActiveIfMasterOn() {
        if (EqRepository.settings.value.isMasterEnabled && !EqRepository.isServiceRunning.value) {
            AudioService.start(getApplication())
        }
    }

    override fun onCleared() {
        EqRepository.releaseBluetoothMonitor()
        super.onCleared()
    }
}
