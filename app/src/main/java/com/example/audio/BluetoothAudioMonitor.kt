package com.example.audio

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * Monitors Bluetooth A2DP audio output devices in real time using both:
 * 1. [AudioManager.AudioDeviceCallback] (requires no runtime permission and works immediately).
 * 2. [BluetoothA2dp] connection state broadcasts & profile check when Bluetooth permission is granted.
 */
class BluetoothAudioMonitor(
    context: Context,
    private val onStatusChanged: (BluetoothAudioStatus) -> Unit,
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var isStarted = false

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            refresh()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            refresh()
        }
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refresh()
        }
    }

    fun start() {
        if (isStarted) return
        isStarted = true

        audioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)

        val filter = IntentFilter().apply {
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        }
        ContextCompat.registerReceiver(
            appContext,
            bluetoothReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED,
        )

        refresh()
    }

    fun stop() {
        if (!isStarted) return
        isStarted = false

        runCatching { audioManager.unregisterAudioDeviceCallback(audioDeviceCallback) }
        runCatching { appContext.unregisterReceiver(bluetoothReceiver) }
    }

    @SuppressLint("MissingPermission")
    fun refresh() {
        val hasBtPermission = hasBluetoothConnectPermission()

        // 1. Primary detection via AudioManager output devices (reliable & zero-permission)
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val a2dpDevice = outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
        val bleAudioDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            outputs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
            }
        } else {
            null
        }

        val activeDevice = a2dpDevice ?: bleAudioDevice
        if (activeDevice != null) {
            val typeLabel = if (activeDevice == a2dpDevice) "A2DP" else "LE Audio"
            val name = activeDevice.productName?.toString()?.takeIf { it.isNotBlank() }
                ?: "Bluetooth Audio Device"
            onStatusChanged(
                BluetoothAudioStatus(
                    isConnected = true,
                    deviceName = name,
                    connectionType = typeLabel,
                    needsBluetoothPermission = !hasBtPermission,
                )
            )
            return
        }

        // 2. Secondary fallback via BluetoothAdapter A2DP profile state (when permission granted)
        var a2dpProfileConnected = false
        if (hasBtPermission) {
            val btManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = btManager?.adapter
            if (adapter != null && adapter.isEnabled) {
                a2dpProfileConnected = runCatching {
                    adapter.getProfileConnectionState(BluetoothProfile.A2DP) ==
                        BluetoothProfile.STATE_CONNECTED
                }.getOrDefault(false)
            }
        }

        onStatusChanged(
            BluetoothAudioStatus(
                isConnected = a2dpProfileConnected,
                deviceName = if (a2dpProfileConnected) "Bluetooth A2DP Device" else null,
                connectionType = "A2DP",
                needsBluetoothPermission = !hasBtPermission,
            )
        )
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
