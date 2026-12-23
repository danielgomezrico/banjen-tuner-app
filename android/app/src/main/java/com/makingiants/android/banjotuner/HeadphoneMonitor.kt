package com.makingiants.android.banjotuner

import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager

/** Tells whether sound goes to the ears instead of the room, where the microphone would hear it. */
class HeadphoneMonitor(
    private val audioManager: AudioManager,
    private val onChange: (Boolean) -> Unit,
) {
    // A2DP can also be a speaker; Android doesn't say which without a Bluetooth permission.
    private val headphoneTypes =
        setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_HEARING_AID,
        )

    private val callback =
        object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(devices: Array<out AudioDeviceInfo>) = onChange(isConnected())

            override fun onAudioDevicesRemoved(devices: Array<out AudioDeviceInfo>) = onChange(isConnected())
        }

    fun isConnected(): Boolean = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in headphoneTypes }

    fun start() = audioManager.registerAudioDeviceCallback(callback, null)

    fun stop() = audioManager.unregisterAudioDeviceCallback(callback)
}
