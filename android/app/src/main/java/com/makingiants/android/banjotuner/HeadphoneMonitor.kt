package com.makingiants.android.banjotuner

import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager

/** Tells whether sound goes to the ears instead of the room, where the microphone would hear it. */
class HeadphoneMonitor(
    private val audioManager: AudioManager,
    private val onChange: (Boolean) -> Unit,
) {
    private val headphoneTypes =
        setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_HEARING_AID,
        )

    // A2DP can be headphones or a speaker; Android doesn't say which without a Bluetooth permission.
    // Taken as a speaker, because there the microphone would hear Banjen's own tone.
    private val speakerTypes =
        setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
        )

    private val callback =
        object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(devices: Array<out AudioDeviceInfo>) = onChange(isConnected())

            override fun onAudioDevicesRemoved(devices: Array<out AudioDeviceInfo>) = onChange(isConnected())
        }

    fun isConnected(): Boolean {
        val types = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
        return types.any { it in headphoneTypes } && types.none { it in speakerTypes }
    }

    fun start() = audioManager.registerAudioDeviceCallback(callback, null)

    fun stop() = audioManager.unregisterAudioDeviceCallback(callback)
}
