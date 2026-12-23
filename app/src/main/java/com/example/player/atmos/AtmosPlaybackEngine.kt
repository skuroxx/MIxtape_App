package com.example.player.atmos

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Mixtape Atmos Playback Engine: decides whether this device can play Atmos right now, and reports how it is being played.
 *
 * It does not add a renderer of its own. Decoding and passthrough are done by the player that already exists:
 *   - ExoPlayer's MediaCodecAudioRenderer picks the Dolby decoder for "audio/eac3-joc" (decoder fallback is on), and
 *   - DefaultAudioSink (inside NativeDspRenderersFactory) switches to E-AC-3 / E-AC-3 JOC passthrough when the output
 *     route accepts it. Passthrough bypasses every PCM stage, so the DSP chain needs no special case; decoded multichannel
 *     PCM goes through the same chain, which already handles up to 8 channels.
 * What this object adds is the part that was missing around them:
 *   1. a compatibility check ([AtmosCompatibility]) so the addon is only asked for tracks the device can actually play,
 *   2. a live view of the route (re-probed when headphones / HDMI / Bluetooth connect or disconnect), and
 *   3. what is really happening to the active stream (passthrough, decoded, or not Atmos), taken from the AudioTrack
 *      the player opened, for the Audio Pipeline sheet and settings.
 *
 * Thread-safe: probes run on whatever thread asks; state is a StateFlow.
 */
object AtmosPlaybackEngine {

    /** What the active track is doing. */
    enum class Delivery { NONE, PASSTHROUGH, DECODED, UNKNOWN }

    data class State(
        val compatibility: AtmosCompatibility = decideAtmosRoute(AtmosDeviceFacts()),
        /** True while the track that is playing came from the Atmos provider. */
        val streamActive: Boolean = false,
        val delivery: Delivery = Delivery.NONE,
        val channelCount: Int = 0
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    @Volatile private var lastProbeMs = 0L
    @Volatile private var routeDirty = true
    @Volatile private var callbackRegistered = false
    @Volatile private var lastEncoding = 0
    @Volatile private var lastChannels = 0

    /** Re-probe at least this often even without a device callback (some routes change without one). */
    private const val PROBE_MAX_AGE_MS = 15_000L

    /** Registers for output-route changes. Idempotent; safe to call from anywhere with any context. */
    fun start(context: Context) {
        if (callbackRegistered) return
        synchronized(this) {
            if (callbackRegistered) return
            val app = context.applicationContext
            runCatching {
                val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.registerAudioDeviceCallback(object : AudioDeviceCallback() {
                    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) { routeDirty = true }
                    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) { routeDirty = true }
                }, Handler(Looper.getMainLooper()))
                callbackRegistered = true
            }
        }
    }

    /** Current compatibility, probing again when the route changed or the last answer is old. */
    fun compatibility(context: Context): AtmosCompatibility {
        start(context)
        val now = android.os.SystemClock.elapsedRealtime()
        if (routeDirty || now - lastProbeMs > PROBE_MAX_AGE_MS) refresh(context)
        return _state.value.compatibility
    }

    /** True when the device can play Atmos on the current route. Gate for asking the addon at all. */
    fun isEligible(context: Context): Boolean = compatibility(context).canPlay

    fun refresh(context: Context) {
        val result = decideAtmosRoute(AtmosDeviceProbe.probe(context.applicationContext))
        lastProbeMs = android.os.SystemClock.elapsedRealtime()
        routeDirty = false
        _state.update { it.copy(compatibility = result) }
    }

    /** The player started a stream: [isAtmos] = it came from the Atmos provider. */
    fun onActiveStream(isAtmos: Boolean) {
        _state.update { it.copy(streamActive = isAtmos, delivery = if (isAtmos) deliveryFor(lastEncoding, lastChannels) else Delivery.NONE) }
    }

    /** The AudioTrack the player opened for the active deck (0 = released). Called from the diagnostics listener. */
    fun onAudioTrack(encoding: Int, sampleRate: Int, channelCount: Int) {
        lastEncoding = encoding
        lastChannels = channelCount
        _state.update {
            it.copy(delivery = if (it.streamActive) deliveryFor(encoding, channelCount) else Delivery.NONE, channelCount = channelCount)
        }
    }

    /** Pure: an AudioTrack in a Dolby encoding means the bitstream went straight out; any PCM means it was decoded. */
    internal fun deliveryFor(encoding: Int, channelCount: Int): Delivery = when {
        encoding == C.ENCODING_E_AC3_JOC || encoding == C.ENCODING_E_AC3 -> Delivery.PASSTHROUGH
        encoding == 0 && channelCount == 0 -> Delivery.UNKNOWN
        else -> Delivery.DECODED
    }

    /** One line for the Audio Pipeline sheet, or null when the active track is not Atmos. */
    fun pipelineLabel(s: State = _state.value): String? {
        if (!s.streamActive) return null
        return when (s.delivery) {
            Delivery.PASSTHROUGH -> "Dolby Atmos \u2022 passthrough"
            Delivery.DECODED -> "Dolby Atmos \u2022 decoded" + if (s.channelCount > 0) " (${s.channelCount} ch)" else ""
            else -> "Dolby Atmos"
        }
    }

    internal fun resetForTest() {
        _state.value = State()
        lastProbeMs = 0L
        routeDirty = true
        lastEncoding = 0
        lastChannels = 0
    }
}
