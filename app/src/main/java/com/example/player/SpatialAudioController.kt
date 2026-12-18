package com.example.player

import android.content.Context
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.Spatializer
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/**
 * 3D Spatial Audio controller. ONE spatial engine at a time:
 * - Mixtape's built-in 3D Binaural/Surround PCM DSP ([ExperimentalAudioProcessor]) is the engine, so it works on
 *   every Android version even when the OEM omits Android's system Spatializer HAL.
 * - Android's own Spatializer is never combined with it. The old design paired the two (the stream was marked
 *   [C.SPATIALIZATION_BEHAVIOR_AUTO] whenever the system Spatializer was ready), which spatialised the same audio
 *   twice. The stream is now always marked [C.SPATIALIZATION_BEHAVIOR_NEVER] for Mixtape's player.
 * - Automatically turns off if headphones are disconnected (speaker output cannot be spatialized).
 */
class SpatialAudioController(
    private val context: Context,
    private val onAutoDisabled: (reason: String) -> Unit
) {
    sealed class SupportResult {
        /**
         * [usingSystemSpatializer] is always false now (see the class comment). [systemSpatializerBypassed] is true
         * when Android's Spatializer could have processed this stream but is being kept out so audio is not
         * spatialised twice.
         */
        data class Supported(
            val usingSystemSpatializer: Boolean,
            val systemSpatializerBypassed: Boolean = false
        ) : SupportResult()
        data class Unsupported(val reason: String) : SupportResult()
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var spatializerListener: Any? = null
    private var deviceCallback: AudioDeviceCallback? = null
    private var isEnabledLocally = false

    fun checkSupport(): SupportResult = checkSupport(context)

    @OptIn(UnstableApi::class)
    fun apply(player: ExoPlayer, enable: Boolean): SupportResult {
        if (enable) {
            val support = checkSupport()
            if (support is SupportResult.Unsupported) {
                setPlayerSpatialBehavior(player, false)
                isEnabledLocally = false
                unregisterListeners()
                return support
            }
            // never hand the stream to the system Spatializer while Mixtape's own DSP is processing it
            setPlayerSpatialBehavior(player, false)
            isEnabledLocally = true
            registerListenersIfNeeded(player)
            return support
        } else {
            isEnabledLocally = false
            setPlayerSpatialBehavior(player, false)
            unregisterListeners()
            return SupportResult.Supported(usingSystemSpatializer = false)
        }
    }

    @OptIn(UnstableApi::class)
    private fun setPlayerSpatialBehavior(player: ExoPlayer, enableSystemSpatializer: Boolean) {
        val behavior = if (enableSystemSpatializer) {
            C.SPATIALIZATION_BEHAVIOR_AUTO
        } else {
            C.SPATIALIZATION_BEHAVIOR_NEVER
        }
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setSpatializationBehavior(behavior)
            .build()
        runCatching {
            // Focus is owned centrally by MusicPlaybackService across both decks; enabling ExoPlayer's
            // internal AudioFocusManager causes an intra-process AUDIOFOCUS_LOSS collision that pauses playback.
            player.setAudioAttributes(attrs, /* handleAudioFocus = */ false)
        }
    }

    private fun registerListenersIfNeeded(player: ExoPlayer) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && spatializerListener == null) {
            val spatializer = audioManager.spatializer
            if (spatializer.immersiveAudioLevel != Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE) {
                val listener = object : Spatializer.OnSpatializerStateChangedListener {
                    override fun onSpatializerEnabledChanged(spat: Spatializer, enabled: Boolean) {
                        reevaluate(player)
                    }

                    override fun onSpatializerAvailableChanged(spat: Spatializer, available: Boolean) {
                        reevaluate(player)
                    }
                }
                runCatching {
                    spatializer.addOnSpatializerStateChangedListener(
                        ContextCompat.getMainExecutor(context),
                        listener
                    )
                    spatializerListener = listener
                }
            }
        }
        if (deviceCallback == null) {
            val cb = object : AudioDeviceCallback() {
                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    reevaluate(player)
                }

                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                    reevaluate(player)
                }
            }
            runCatching {
                audioManager.registerAudioDeviceCallback(cb, Handler(Looper.getMainLooper()))
                deviceCallback = cb
            }
        }
    }

    private fun reevaluate(player: ExoPlayer) {
        if (!isEnabledLocally) return
        val check = checkSupport()
        if (check is SupportResult.Unsupported) {
            isEnabledLocally = false
            setPlayerSpatialBehavior(player, false)
            unregisterListeners()
            onAutoDisabled("3D Spatial Audio turned off: headphones disconnected.")
        } else if (check is SupportResult.Supported) {
            setPlayerSpatialBehavior(player, false)
        }
    }

    fun release() {
        isEnabledLocally = false
        unregisterListeners()
    }

    private fun unregisterListeners() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            (spatializerListener as? Spatializer.OnSpatializerStateChangedListener)?.let {
                runCatching { audioManager.spatializer.removeOnSpatializerStateChangedListener(it) }
            }
        }
        spatializerListener = null
        deviceCallback?.let {
            runCatching { audioManager.unregisterAudioDeviceCallback(it) }
        }
        deviceCallback = null
    }

    companion object {
        fun checkSupport(context: Context): SupportResult {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (!hasHeadphonesConnected(audioManager)) {
                return SupportResult.Unsupported(
                    "Connect wired, USB, or Bluetooth headphones to use 3D Spatial Audio. Speaker output cannot be spatialized."
                )
            }
            val systemAvailable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                isSystemSpatializerReadyApi33(audioManager)
            } else {
                false
            }
            return SupportResult.Supported(usingSystemSpatializer = false, systemSpatializerBypassed = systemAvailable)
        }

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        private fun isSystemSpatializerReadyApi33(audioManager: AudioManager): Boolean {
            return runCatching {
                val spatializer = audioManager.spatializer
                if (spatializer.immersiveAudioLevel == Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE) {
                    return false
                }
                if (!spatializer.isAvailable || !spatializer.isEnabled) {
                    return false
                }
                val platformAttrs = PlatformAudioAttributes.Builder()
                    .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                    .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val multichannelFormat = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(48000)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_5POINT1)
                    .build()
                spatializer.canBeSpatialized(platformAttrs, multichannelFormat)
            }.getOrDefault(false)
        }

        private fun hasHeadphonesConnected(audioManager: AudioManager): Boolean {
            val outputs = runCatching {
                audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            }.getOrNull() ?: return false
            return outputs.any { device ->
                when (device.type) {
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_USB_DEVICE -> true
                    else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        (device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
                }
            }
        }
    }
}
