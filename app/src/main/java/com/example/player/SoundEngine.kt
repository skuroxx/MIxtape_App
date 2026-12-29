package com.example.player

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.media.audiofx.Equalizer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.Player
import com.example.audio.eq.BitPerfectMixer
import com.example.audio.eq.BitPerfectStatus
import com.example.player.dsp.OutputRouter
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.ln
import kotlin.math.pow

/**
 * (The EQ / preamp now run in the native PCM layer, [com.example.player.dsp.NativeDspProcessor]; the platform effects
 * below stay as the fallback for formats the layer does not handle, or if the native library is unavailable.)
 *
 * Mixtape's audiophile output chain (EQ presets, preamp, Pure Direct, USB DAC routing, hi-res output), built on the platform's own audio effects so it works with every codec the player
 * decodes (Opus, AAC, MP3, FLAC...) and costs no extra decoder:
 *
 *   decoder (Opus / AAC ...) -> [Equalizer + Bass boost + Loudness / preamp] -> output device (speaker / BT / USB DAC)
 *
 *  - **EQ presets** are curves over frequency; they are mapped onto whatever bands the device equaliser has.
 *  - **Preamp** +dB uses the loudness enhancer, -dB lowers the player volume (see [preampLinear]).
 *  - **Pure Direct** releases every effect, ignores loudness normalisation and in-app volume: an untouched PCM path.
 *  - **USB DAC**: the player is pointed at the USB audio device while one is connected; on Android 14+ the device is
 *    also asked for BIT_PERFECT mixing (no resampling, no mixing, no software volume).
 *
 * [SoundEngine] holds the settings (shared by the UI, the controller and the service, which live in one process);
 * [SoundEngineBinder] applies them to the ExoPlayer inside [MusicPlaybackService].
 */
object SoundEngine {

    data class Config(
        val eqEnabled: Boolean = false,
        val eqPreset: String = "Acoustic Neutral",
        val preampDb: Float = 0f,
        val pureDirect: Boolean = false,
        val preferUsbDac: Boolean = true,
        /** The output the listener picked (OutputSelection key); blank = automatic. */
        val preferredOutputKey: String = "",
        val bitPerfect: Boolean = false,
        val skipSilence: Boolean = false,
        /** Original Quality: temporary non-destructive bypass of all processing. */
        val originalQuality: Boolean = false,
        /**
         * Every EQ profile (shared + per output) and the switching rule. The native DSP core picks the profile for the
         * output that is active right now; [eqEnabled] / [eqPreset] / [preampDb] above mirror the shared profile and
         * are what the platform-Equalizer fallback uses.
         */
        val routing: com.example.audio.eq.EqRouting? = null,
        /** Adds [com.example.audio.eq.StudioClarity] after the EQ (native engine only). */
        val studioClarity: Boolean = false,
        val clarityStrength: Float = 1f,
        /** Extra bass and kick after the EQ (native engine only). */
        val bassPunch: com.example.audio.eq.BassPunch = com.example.audio.eq.BassPunch.OFF
    ) {
        /** Nothing may touch the signal: no effects, no normalisation, no software volume. */
        val direct: Boolean get() = pureDirect || bitPerfect || originalQuality
    }

    private val _config = MutableStateFlow(Config())
    val config: StateFlow<Config> = _config.asStateFlow()

    private val _trackNormalizationDb = MutableStateFlow(0f)
    val trackNormalizationDb: StateFlow<Float> = _trackNormalizationDb.asStateFlow()

    /** Sample rate + encoding (Media3 constant) of the PCM stream the DSP front stage last configured, or null. */
    data class StreamPcm(val sampleRate: Int, val encoding: Int)

    private val _streamPcm = MutableStateFlow<StreamPcm?>(null)
    val streamPcm: StateFlow<StreamPcm?> = _streamPcm.asStateFlow()
    internal fun setStreamPcm(sampleRate: Int, encoding: Int) {
        val next = StreamPcm(sampleRate, encoding)
        if (_streamPcm.value != next) _streamPcm.value = next
    }

    /** How far the bit-perfect request got. Only [BitPerfectStatus.isEngaged] values mean a mixer was really set. */
    private val _bitPerfectStatus = MutableStateFlow(BitPerfectStatus.NOT_REQUESTED)
    val bitPerfectStatus: StateFlow<BitPerfectStatus> = _bitPerfectStatus.asStateFlow()

    /** Rate + encoding of the bit-perfect mixer entry Android confirmed, or null when none is engaged. */
    private val _bitPerfectMixer = MutableStateFlow<StreamPcm?>(null)
    val bitPerfectMixer: StateFlow<StreamPcm?> = _bitPerfectMixer.asStateFlow()

    /** True while the platform-effects fallback is active and had to cap a positive gain (it has no limiter of its own). */
    private val _fallbackGainCapped = MutableStateFlow(false)
    val fallbackGainCapped: StateFlow<Boolean> = _fallbackGainCapped.asStateFlow()

    /** Product name of the connected USB audio device, or null. */
    private val _usbDac = MutableStateFlow<String?>(null)
    val usbDac: StateFlow<String?> = _usbDac.asStateFlow()

    fun update(config: Config) { _config.value = config }

    fun setTrackNormalizationDb(gainDb: Float) {
        val clamped = gainDb.coerceIn(-10f, 10f)
        if (kotlin.math.abs(_trackNormalizationDb.value - clamped) > 0.05f) {
            _trackNormalizationDb.value = clamped
        }
    }

    /**
     * Native DSP stage state, tracked PER DECK ([NativeStageTracker]) because every deck (crossfade runs two) has its own
     * FRONT and FINAL processor. The headline flags follow the ACTIVE deck: only the audible stream's FRONT decides who
     * applies its ReplayGain, EQ and preamp, so a healthy standby deck can no longer mask a failed active one. FINAL (the
     * limiter) never signals that ReplayGain is active. [frontActiveFor] answers for a specific deck (the outgoing one
     * during a fade).
     */
    private val stages = NativeStageTracker()
    private val _frontPcmActive = MutableStateFlow(false)
    private val _finalPcmActive = MutableStateFlow(false)
    private val _anyNativePcmActive = MutableStateFlow(false)
    private val _stageVersion = MutableStateFlow(0)
    val frontPcmActive: StateFlow<Boolean> = _frontPcmActive.asStateFlow()
    val finalPcmActive: StateFlow<Boolean> = _finalPcmActive.asStateFlow()
    val anyNativePcmActive: StateFlow<Boolean> = _anyNativePcmActive.asStateFlow()
    /** Bumps on every stage or active-deck change, so per-deck consumers can re-reconcile even when the headline flags do not move. */
    internal val stageVersion: StateFlow<Int> = _stageVersion.asStateFlow()

    internal fun setNativeStageActive(front: Boolean, active: Boolean, deckId: Int = NativeStageTracker.DEFAULT_DECK) {
        synchronized(this) { publishStages(stages.set(front, active, deckId)) }
    }

    /** The deck that is audible now (set when a crossfade commits or the active deck is created). */
    internal fun setActiveDeck(deckId: Int) {
        synchronized(this) { publishStages(stages.setActiveDeck(deckId)) }
    }

    internal fun frontActiveFor(deckId: Int): Boolean = stages.frontActiveFor(deckId)

    /**
     * During a crossfade the outgoing deck still plays ITS track, whose ReplayGain differs from the new active track's
     * [trackNormalizationDb]. The controller pins the outgoing deck's value here for the length of the fade (null clears it)
     * so that deck's platform effects keep matching the audio it is actually playing.
     */
    private val pinnedDeckNormalization = java.util.concurrent.ConcurrentHashMap<Int, Float>()

    internal fun pinDeckNormalization(deckId: Int, gainDb: Float?) {
        if (gainDb == null) pinnedDeckNormalization.remove(deckId) else pinnedDeckNormalization[deckId] = gainDb.coerceIn(-10f, 10f)
        _stageVersion.update { it + 1 }
    }

    internal fun normalizationDbFor(deckId: Int): Float = pinnedDeckNormalization[deckId] ?: _trackNormalizationDb.value

    private fun publishStages(s: NativeStageTracker.State) {
        _frontPcmActive.value = s.frontActive
        _finalPcmActive.value = s.finalActive
        _anyNativePcmActive.value = s.anyActive
        _stageVersion.update { it + 1 }
    }

    /** Tests: forget every stage, as if no processor had ever been configured. */
    internal fun resetNativeStagesForTest() {
        synchronized(this) { stages.reset(); publishStages(stages.state()) }
    }

    /**
     * The ACTIVE output profile (device override or shared), resolved from the current settings and the detected route.
     * Always computed fresh, so it can never be a stale copy of the shared preamp. See [EffectiveOutput].
     */
    internal fun effectiveOutput(): EffectiveOutput.Resolved = resolveActive(_config.value, OutputRouter.kind.value)

    /** Resolves [c] for an explicit detected route. The native publisher and the Kotlin gain code both go through here. */
    internal fun resolveActive(c: Config, detected: com.example.audio.eq.OutputKind): EffectiveOutput.Resolved =
        EffectiveOutput.resolve(
            c.routing, com.example.audio.eq.ResolvedEq(eqEnabled = c.eqEnabled, eqPreset = c.eqPreset, preampDb = c.preampDb), detected
        )

    /** Preamp (dB) of the active output profile: the one value Kotlin gain code and the native DSP both use. */
    internal fun effectivePreampDb(): Float = effectiveOutput().preampDb

    /** Emits whenever the active profile's preamp changes: a settings edit, a different saved profile, or a route change. */
    internal fun effectivePreampChanges(): Flow<Float> =
        combine(_config, OutputRouter.kind) { c, k -> resolveActive(c, k).preampDb }.distinctUntilChanged()

    /**
     * Linear PLAYER volume factor the fallback chain carries for preamp + ReplayGain together (see [FallbackGainPlan]).
     * 1 in direct modes and while the native FRONT stage applies the gain on the samples.
     */
    fun preampLinear(): Float {
        val c = _config.value
        if (c.direct || _frontPcmActive.value) return 1f
        return FallbackGainPlan.plan(effectivePreampDb(), _trackNormalizationDb.value).playerLinear
    }

    /** Frequency (Hz) -> gain (dB) control points. Interpolated on a log-frequency axis. */
    private val curves: LinkedHashMap<String, List<Pair<Float, Float>>> = linkedMapOf(
        "Acoustic Neutral" to listOf(60f to 0f, 1000f to 0f, 14000f to 0f),
        "Bass Boost" to listOf(60f to 6f, 150f to 4f, 400f to 1f, 1000f to 0f, 4000f to 0f, 14000f to 0f),
        "Vocal Clarity" to listOf(80f to -2f, 300f to -1f, 1000f to 2f, 3000f to 4f, 6000f to 2f, 14000f to 0f),
        "Electronic Pulse" to listOf(60f to 5f, 250f to 1f, 1000f to -1f, 4000f to 3f, 14000f to 5f),
        "Concert Hall" to listOf(60f to 3f, 250f to 1f, 1000f to 0f, 4000f to 2f, 12000f to 4f),
        "Treble Boost" to listOf(100f to 0f, 2000f to 1f, 6000f to 4f, 14000f to 6f),
        "Hip-Hop" to listOf(60f to 6f, 150f to 3f, 800f to -1f, 3000f to 2f, 12000f to 3f),
        "Loudness" to listOf(60f to 5f, 250f to 1f, 1000f to -1f, 4000f to 1f, 12000f to 5f)
    )

    val presetNames: List<String> get() = curves.keys.toList()

    private val bassStrength = mapOf("Bass Boost" to 450, "Hip-Hop" to 350, "Electronic Pulse" to 250, "Loudness" to 250)

    internal fun gainAt(preset: String, hz: Float): Float {
        val pts = curves[preset] ?: curves.getValue("Acoustic Neutral")
        if (hz <= pts.first().first) return pts.first().second
        if (hz >= pts.last().first) return pts.last().second
        for (i in 0 until pts.size - 1) {
            val (f0, g0) = pts[i]
            val (f1, g1) = pts[i + 1]
            if (hz in f0..f1) {
                val t = (ln(hz) - ln(f0)) / (ln(f1) - ln(f0))
                return g0 + (g1 - g0) * t
            }
        }
        return 0f
    }

    internal fun bassFor(preset: String): Int = bassStrength[preset] ?: 0

    /**
     * Applies [SoundEngine.config] to one ExoPlayer. Create it after the player, [release] it with the player.
     * Everything runs on the main thread (the effect objects are cheap to create / change).
     */
    class Binder(private val context: Context, initialPlayer: ExoPlayer) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        /** The ACTIVE (audible-on-purpose) deck: output routing and skip-silence follow it. */
        private var player: ExoPlayer = initialPlayer
        private var bitPerfectDevice: AudioDeviceInfo? = null

        /**
         * Effects are per AUDIO SESSION and every deck has its own. Both decks keep their effect set for as long as the
         * deck exists, so the incoming deck is already configured before its first audible sample and the outgoing deck
         * keeps its effects until its fade-out is over (an effect set is released only with its deck or its session).
         */
        private val ledger = SessionLedger()
        private val deckListeners = HashMap<ExoPlayer, Player.Listener>()
        /** deck -> the id its native processors report under ([NativeStageTracker]); decides that deck's own gain owner. */
        private val deckIds = HashMap<ExoPlayer, Int>()

        private val main = Handler(Looper.getMainLooper())
        private val reapply = Runnable { applyOutput() }

        // A USB DAC's mixer list is often not ready at the event itself, so apply now and once more after it settles.
        private fun onDevicesChanged() {
            applyOutput()
            main.removeCallbacks(reapply)
            main.postDelayed(reapply, 600L)
        }

        private val deviceCallback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = onDevicesChanged()
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = onDevicesChanged()
        }

        private val playerListener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // The active route can change without any device being added or removed (the system output switcher,
                // a Bluetooth link settling). Starting playback is a cheap moment to make sure the route is current.
                if (isPlaying) OutputRouter.requestRefresh()
            }
        }

        init {
            player.addListener(playerListener)
            attachDeck(player)
            runCatching { audioManager.registerAudioDeviceCallback(deviceCallback, main) }
            // ONE reconcile for every input of the fallback effect chain. Each input only marks "something changed";
            // reconcileEffects() reads the current values itself, so the order the inputs arrive in never matters
            // (metadata before DSP, DSP before metadata, route before settings, ...).
            scope.launch {
                combine(
                    config, stageVersion, trackNormalizationDb, OutputRouter.kind,
                    ExperimentalAudioEngine.config.map { it.isSkullCrusherActive }.distinctUntilChanged()
                ) { _, _, _, _, _ -> }.collect { reconcileEffects() }
            }
            // the bit-perfect mixer entry should match the stream that is playing, so re-pick when its format changes
            scope.launch { streamPcm.collect { if (_config.value.bitPerfect) applyOutput() } }
            scope.launch {
                config.collect {
                    applyOutput()
                    // skipping silence removes samples from the stream: not allowed in the untouched-signal modes
                    runCatching { player.setSkipSilenceEnabled(it.skipSilence && !it.direct) }
                }
            }
        }

        /**
         * Starts managing effects for [deck]'s audio session (idempotent). Call it as soon as a deck exists, which for the
         * standby deck is BEFORE it can be heard.
         */
        fun attachDeck(deck: ExoPlayer, deckId: Int = NativeStageTracker.DEFAULT_DECK) {
            if (deckListeners.containsKey(deck)) return
            deckIds[deck] = deckId
            val l = object : Player.Listener {
                override fun onAudioSessionIdChanged(audioSessionId: Int) = trackSession(deck, audioSessionId)
            }
            deckListeners[deck] = l
            deck.addListener(l)
            trackSession(deck, deck.audioSessionId)
        }

        /** Stops managing [deck]'s session (the deck is being released). Its effects go; another deck's stay. */
        fun detachDeck(deck: ExoPlayer) {
            deckIds.remove(deck)
            deckListeners.remove(deck)?.let { runCatching { deck.removeListener(it) } }
            ledger.detach(deck).release.forEach { PlatformEffectRegistry.release(it, PlatformEffectRegistry.HOLDER_SOUND) }
        }

        private fun trackSession(deck: ExoPlayer, id: Int) {
            ledger.attach(deck, id).release.forEach { PlatformEffectRegistry.release(it, PlatformEffectRegistry.HOLDER_SOUND) }
            reconcileEffects()
        }

        /** Moves output routing to the new active deck when dual-deck crossfade swaps ExoPlayers. Effects stay put. */
        fun rebindPlayer(newPlayer: ExoPlayer) {
            if (newPlayer === player) return
            runCatching { player.removeListener(playerListener) }
            player = newPlayer
            player.addListener(playerListener)
            attachDeck(newPlayer)
            applyOutput()
            runCatching { player.setSkipSilenceEnabled(_config.value.skipSilence && !_config.value.direct) }
        }

        /**
         * Brings every live session's platform effects in line with the one plan for the current state ([PlatformEffectsPlan]).
         * Existing effect objects are updated in place, never duplicated.
         */
        private fun reconcileEffects() {
            val out = effectiveOutput()
            val profile = out.profile
            val direct = _config.value.direct
            val bass = bassFor(profile.eqPreset)
            // headline flag for the diagnostics: the ACTIVE deck's plan
            _fallbackGainCapped.value = PlatformEffectsPlan.plan(
                direct, _frontPcmActive.value, profile.eqEnabled, bass, out.preampDb, _trackNormalizationDb.value
            ).capped
            // Each deck's session gets its OWN plan: its own FRONT state and, during a fade, its own track's ReplayGain.
            for ((deck, deckId) in deckIds.toList()) {
                val sid = deck.audioSessionId
                if (sid == 0 || sid == -1) continue
                val plan = PlatformEffectsPlan.plan(
                    direct = direct,
                    frontActive = frontActiveFor(deckId),
                    eqEnabled = profile.eqEnabled,
                    presetBassStrength = bass,
                    preampDb = out.preampDb,
                    normalizationDb = normalizationDbFor(deckId)
                )
                if (plan.isEmpty) {
                    PlatformEffectRegistry.release(sid, PlatformEffectRegistry.HOLDER_SOUND)
                    continue
                }
                val preset = profile.eqPreset
                PlatformEffectRegistry.applyEqAndGain(
                    sid, PlatformEffectRegistry.HOLDER_SOUND,
                    eqKey = if (plan.equalizer) preset else null,
                    bandLevels = if (plan.equalizer) { eq -> applyPreset(eq, preset) } else null,
                    enhancerMb = plan.enhancerMb
                )
                PlatformEffectRegistry.requestBass(
                    sid, PlatformEffectRegistry.HOLDER_SOUND, BassBoostArbiter.Owner.PRESET, plan.presetBassStrength
                )
            }
        }

        private fun applyPreset(eq: Equalizer, preset: String) {
            val range = eq.bandLevelRange
            val lo = range[0].toInt()
            val hi = range[1].toInt()
            for (band in 0 until eq.numberOfBands) {
                val centerHz = eq.getCenterFreq(band.toShort()) / 1000f
                val mB = (gainAt(preset, centerHz) * 100f).toInt().coerceIn(lo, hi)
                eq.setBandLevel(band.toShort(), mB.toShort())
            }
        }

        private fun findUsbDevice(): AudioDeviceInfo? = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { d ->
                d.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    (Build.VERSION.SDK_INT >= 26 && d.type == AudioDeviceInfo.TYPE_USB_HEADSET)
            }
        }.getOrNull()

        private fun applyOutput() {
            val c = _config.value
            val usb = findUsbDevice()
            _usbDac.value = usb?.productName?.toString()?.takeIf { it.isNotBlank() } ?: usb?.let { "USB audio device" }
            // The output the listener picked wins when it is connected; otherwise the USB DAC rule; otherwise the system routes.
            val devices = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.isSink } }
                .getOrDefault(emptyList())
            val chosen = OutputSelection.pick(
                preferredKey = c.preferredOutputKey,
                preferUsb = c.preferUsbDac || c.bitPerfect,
                devices = devices.map { OutputCandidate(it.id, outputKeyOf(it), it.type, it.productName?.toString().orEmpty()) }
            )
            val target = chosen?.let { pick -> devices.firstOrNull { it.id == pick.id } }
            runCatching { player.setPreferredAudioDevice(target) }
                .onFailure { Log.w(TAG, "Preferred audio device refused: ${it.message}") }
            // Bit-perfect only exists on a USB DAC: playing through another output means it cannot be engaged.
            val bitPerfectDevice = when {
                target == null -> if (c.bitPerfect) usb else null
                OutputSelection.isUsb(target.type) -> target
                else -> null
            }
            applyBitPerfect(bitPerfectDevice, c.bitPerfect, usbPresent = usb != null)
        }

        private var lastMixerKey: String? = null

        /** Forgets the mixer first, then asks Android to clear it: clearing a device that was just unplugged can throw. */
        @Suppress("NewApi")
        private fun clearMixer(attrs: android.media.AudioAttributes) {
            val old = bitPerfectDevice
            bitPerfectDevice = null
            lastMixerKey = null
            _bitPerfectMixer.value = null
            old?.let { runCatching { audioManager.clearPreferredMixerAttributes(attrs, it) } }
        }

        /**
         * Asks Android 14+ for a bit-perfect mixer on the USB DAC, choosing the entry that matches the stream that is
         * playing, and records how far it got in [bitPerfectStatus]. Without this the setting could say "bit-perfect"
         * while nothing was engaged (older Android, no USB device, a DAC without the mixer, a refused request).
         */
        @Suppress("NewApi")
        private fun applyBitPerfect(device: AudioDeviceInfo?, requested: Boolean, usbPresent: Boolean) {
            val osOk = Build.VERSION.SDK_INT >= 34
            if (!osOk) {
                bitPerfectDevice = null
                _bitPerfectStatus.value = BitPerfectStatus.of(requested, false, usbPresent, false, false, false)
                return
            }
            runCatching {
                val attrs = android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                if (!requested || device == null) {
                    clearMixer(attrs)
                    _bitPerfectStatus.value = BitPerfectStatus.of(requested, true, usbPresent, false, false, false)
                    return
                }
                val supported = audioManager.getSupportedMixerAttributes(device)
                val bitPerfect = BooleanArray(supported.size) {
                    supported[it].mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
                }
                val rates = IntArray(supported.size) { supported[it].format.sampleRate }
                val encodings = IntArray(supported.size) { supported[it].format.encoding }
                val stream = streamPcm.value
                val pick = BitPerfectMixer.pick(bitPerfect, rates, encodings, stream?.sampleRate ?: 0, stream?.encoding ?: 0)
                if (pick == null) {
                    clearMixer(attrs)
                    _bitPerfectStatus.value = BitPerfectStatus.of(true, true, true, false, false, false)
                    return
                }
                val key = "${device.id}:${rates[pick.index]}:${encodings[pick.index]}"
                if (key == lastMixerKey && bitPerfectDevice != null) {
                    _bitPerfectStatus.value = BitPerfectStatus.of(true, true, true, true, true, pick.formatMatchesStream)
                    return
                }
                val accepted = audioManager.setPreferredMixerAttributes(attrs, device, supported[pick.index])
                // ask Android what it holds now, instead of trusting the call's return value alone
                val confirmed = accepted && audioManager.getPreferredMixerAttributes(attrs, device)?.mixerBehavior ==
                    AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
                if (confirmed) {
                    bitPerfectDevice = device
                    lastMixerKey = key
                    _bitPerfectMixer.value = StreamPcm(rates[pick.index], encodings[pick.index])
                } else {
                    lastMixerKey = null
                    _bitPerfectMixer.value = null
                }
                _bitPerfectStatus.value = BitPerfectStatus.of(true, true, true, true, confirmed, pick.formatMatchesStream)
            }.onFailure {
                Log.w(TAG, "Bit-perfect mixer unavailable: ${it.message}")
                lastMixerKey = null
                _bitPerfectMixer.value = null
                _bitPerfectStatus.value = BitPerfectStatus.of(requested, true, usbPresent, true, false, false)
            }
        }

        fun release() {
            scope.cancel()
            main.removeCallbacks(reapply)
            runCatching { player.removeListener(playerListener) }
            runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
            if (Build.VERSION.SDK_INT >= 34) applyBitPerfect(null, false, usbPresent = false)
            for ((deck, l) in deckListeners.toList()) runCatching { deck.removeListener(l) }
            deckListeners.clear()
            for (sid in ledger.sessions()) PlatformEffectRegistry.release(sid, PlatformEffectRegistry.HOLDER_SOUND)
        }
    }

    private const val TAG = "SoundEngine"
}
