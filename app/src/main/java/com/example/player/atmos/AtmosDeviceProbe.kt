package com.example.player.atmos

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodecList
import android.os.Build

/** Reads the platform's answers for [AtmosDeviceFacts]. Every call is guarded: a failing probe reports "not supported". */
internal object AtmosDeviceProbe {

    /** Decoders never change while the app runs, so they are looked up once. */
    private val decoders: Pair<Boolean, Boolean> by lazy {
        var joc = false
        var ec3 = false
        runCatching {
            for (info in MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos) {
                if (info.isEncoder) continue
                for (type in info.supportedTypes) {
                    when (type.lowercase()) {
                        "audio/eac3-joc" -> joc = true
                        "audio/eac3" -> ec3 = true
                    }
                }
            }
        }
        joc to ec3
    }

    /** The output route changes (headphones, HDMI, Bluetooth), so this part is asked again each time. */
    fun probe(context: Context): AtmosDeviceFacts {
        var passJoc = false
        var passEc3 = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                fun format(encoding: Int) = AudioFormat.Builder()
                    .setEncoding(encoding)
                    .setSampleRate(48_000)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_5POINT1)
                    .build()
                passJoc = AudioTrack.isDirectPlaybackSupported(format(AudioFormat.ENCODING_E_AC3_JOC), attrs)
                passEc3 = AudioTrack.isDirectPlaybackSupported(format(AudioFormat.ENCODING_E_AC3), attrs)
            }
        }
        var spatial = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val spatializer = (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).spatializer
                spatial = spatializer.isAvailable && spatializer.isEnabled
            }
        }
        return AtmosDeviceFacts(
            jocDecoder = decoders.first,
            eac3Decoder = decoders.second,
            passthroughJoc = passJoc,
            passthroughEac3 = passEc3,
            spatializerActive = spatial
        )
    }
}
