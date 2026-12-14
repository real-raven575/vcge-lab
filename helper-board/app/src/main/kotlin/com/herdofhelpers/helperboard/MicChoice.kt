package com.herdofhelpers.helperboard

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager

/** Which microphones are plugged in or paired right now, for the hold-🎙 choices and Settings. */
object MicChoice {
    const val AUTO = 0
    const val PHONE = 1
    const val BLUETOOTH_MIC = 2
    const val WIRED_MIC = 3

    // 26 = TYPE_BLE_HEADSET (Android 12+), the newer Bluetooth that can carry a mic without call mode on some headsets.
    val BLUETOOTH = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, 26)
    val WIRED = setOf(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADSET)

    fun has(c: Context, types: Set<Int>): Boolean =
        (c.getSystemService(Context.AUDIO_SERVICE) as AudioManager)
            .getDevices(AudioManager.GET_DEVICES_INPUTS).any { it.type in types }

    fun label(choice: Int) = when (choice) {
        PHONE -> "📱 Phone mic"
        BLUETOOTH_MIC -> "🎧 Headset mic"
        WIRED_MIC -> "🔌 Wired or USB mic"
        else -> "🎤 Auto mic"
    }
}
