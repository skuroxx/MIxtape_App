package com.example.ui

import android.media.AudioDeviceInfo
import com.example.ui.components.AudioOutputClassifier
import com.example.ui.components.AudioOutputKind
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioOutputClassifierTest {
    @Test fun phoneSpeakerOnly() {
        assertEquals(AudioOutputKind.SPEAKER, AudioOutputClassifier.classify(listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)))
        assertEquals(AudioOutputKind.SPEAKER, AudioOutputClassifier.classify(emptyList()))
        assertEquals(AudioOutputKind.SPEAKER, AudioOutputClassifier.classify(listOf(AudioDeviceInfo.TYPE_HDMI)))
    }

    @Test fun wiredBluetoothAndUsbAreHeadphones() {
        for (t in listOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_USB_DEVICE, 22 /* USB_HEADSET */, 26 /* BLE_HEADSET */)) {
            assertEquals("type $t", AudioOutputKind.HEADPHONES,
                AudioOutputClassifier.classify(listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, t)))
        }
    }
}
