package com.example.ui.components

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** Where the sound is going right now, as far as Android can tell. */
enum class AudioOutputKind { SPEAKER, HEADPHONES }

object AudioOutputClassifier {
    // Literal values for types newer than minSdk 24 (constants are fixed by the platform).
    private const val TYPE_USB_HEADSET = 22
    private const val TYPE_HEARING_AID = 23
    private const val TYPE_BLE_HEADSET = 26

    private val HEADPHONE_TYPES = setOf(
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        TYPE_USB_HEADSET,
        TYPE_HEARING_AID,
        TYPE_BLE_HEADSET
    )

    /**
     * Android routes to a connected headset/Bluetooth/USB sink in preference to the phone speaker, so any of those being
     * present means "headphones". (Bluetooth speakers are indistinguishable from Bluetooth headphones on the API.)
     */
    fun classify(connectedOutputTypes: Collection<Int>): AudioOutputKind =
        if (connectedOutputTypes.any { it in HEADPHONE_TYPES }) AudioOutputKind.HEADPHONES else AudioOutputKind.SPEAKER

    fun read(audioManager: AudioManager): AudioOutputKind = runCatching {
        classify(audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type })
    }.getOrDefault(AudioOutputKind.SPEAKER)
}

/** Live output kind: updates when headphones / Bluetooth / USB are connected or removed. */
@Composable
fun rememberAudioOutputKind(): AudioOutputKind {
    val context = LocalContext.current
    val audioManager = remember(context) { context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var kind by remember(audioManager) { mutableStateOf(AudioOutputClassifier.read(audioManager)) }
    DisposableEffect(audioManager) {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) { kind = AudioOutputClassifier.read(audioManager) }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) { kind = AudioOutputClassifier.read(audioManager) }
        }
        runCatching { audioManager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper())) }
        onDispose { runCatching { audioManager.unregisterAudioDeviceCallback(callback) } }
    }
    return kind
}
