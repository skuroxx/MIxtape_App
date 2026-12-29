package com.example.playback.dsd

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.player.usb.UsbDirectConfig
import java.nio.ByteBuffer

/**
 * DSD over PCM (DoP 1.0): each 24-bit sample carries 16 DSD bits under a marker byte that alternates 0x05 / 0xFA.
 * A DAC that knows DoP plays the DSD; anything else plays the same bytes as loud noise, so DoP may only ever reach
 * the direct USB route, untouched.
 */
object Dop {
    private var prefs: SharedPreferences? = null
    private var enabledState by mutableStateOf(false)

    @Volatile
    var enabled = false
        private set

    val enabledForUi: Boolean get() = enabledState

    fun init(context: Context) {
        val app = context.applicationContext
        val p = app.getSharedPreferences("dsd_output", Context.MODE_PRIVATE)
        prefs = p
        enabled = p.getBoolean("dop", false)
        enabledState = enabled
        // asked for each time a DSD file is opened; anything missing means the file is converted to PCM instead
        DsdMedia3Extractor.defaultUsbActiveProvider = {
            enabled && UsbDirectConfig.enabled && Build.VERSION.SDK_INT >= 29 && runCatching {
                val usb = com.decent.usbaudio.UsbAudioDevice.getInstance(app)
                usb.findUsbAudioDevice()?.let { usb.hasPermission(it) } == true
            }.getOrDefault(false)
        }
    }

    fun set(on: Boolean) {
        enabled = on
        enabledState = on
        prefs?.edit()?.putBoolean("dop", on)?.apply()
    }

    private val rates = setOf(176_400, 352_800, 705_600)

    /** True when the 24-bit little-endian frames waiting in [buffer] carry DoP markers. Does not move the buffer. */
    fun isDop(buffer: ByteBuffer, sampleRate: Int, channels: Int): Boolean {
        if (sampleRate !in rates || channels <= 0) return false
        val frameBytes = 3 * channels
        val frames = minOf(buffer.remaining() / frameBytes, 32)
        if (frames < 4) return false
        var expected = buffer.get(buffer.position() + 2).toInt() and 0xFF
        if (expected != 0x05 && expected != 0xFA) return false
        for (frame in 0 until frames) {
            for (channel in 0 until channels) {
                val marker = buffer.get(buffer.position() + frame * frameBytes + channel * 3 + 2).toInt() and 0xFF
                if (marker != expected) return false
            }
            expected = expected xor 0xFF // 0x05 <-> 0xFA
        }
        return true
    }

    /** Replaces packed DoP frames with DSD silence, keeping the markers so the DAC stays in DSD mode. */
    fun silence(pcm: ByteArray) {
        var i = 0
        while (i + 2 < pcm.size) {
            pcm[i] = 0x69
            pcm[i + 1] = 0x69
            i += 3
        }
    }
}
