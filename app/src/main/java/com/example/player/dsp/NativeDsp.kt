package com.example.player.dsp

import android.content.Context
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.example.audio.autoeq.EffectiveEq
import com.example.audio.eq.BypassModes
import com.example.audio.eq.EqRouting
import com.example.audio.eq.PcmFallback
import com.example.audio.eq.OutputKind
import com.example.audio.eq.ResolvedEq
import com.example.audio.eq.StudioClarity
import com.example.data.model.ExperimentalSettings
import com.example.player.AudioVisualizerProcessor
import com.example.player.DjFilterAudioProcessor
import com.example.player.EffectiveOutput
import com.example.player.NativeStageTracker
import com.example.player.ExperimentalAudioEngine
import com.example.player.ExperimentalAudioProcessor
import com.example.player.SoundEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/*
 * Native DSP core (libmixtape_dsp) - Kotlin side.
 *
 *   decoder PCM -> [ NativeDspProcessor FRONT ] -> ExperimentalAudioProcessor -> DJ filter -> [ NativeDspProcessor FINAL ]
 *                   ReplayGain + preamp, EQ        Spatial / Skull Crusher /      (only when    the ONE limiter, last stage
 *                   (writes float)                 Fluid stereo (float)           crossfading)  (writes the original encoding)
 *                                                                   -> visualizer (sees the final signal) -> AudioTrack
 *                            |
 *                            +-- JNI: nativeProcess(direct in, direct out)      audio thread, real-time rules
 *
 * Everything between FRONT and FINAL runs in 32-bit float so that boosts above full scale survive until the single
 * limiter at the end instead of being hard-clipped in a 16-bit buffer. FINAL converts back to the stream's original
 * encoding (int16 <-> float is exact, so Pure Direct stays sample-exact).
 *
 *   SoundEngine.config / trackNormalizationDb --> NativeDspControl --> nativePublishParams   control thread,
 *                                                                      lock-free mailbox read by every engine
 *
 * Threading: ExoPlayer calls onConfigure / onFlush / queueInput / onReset from ONE thread (its playback thread),
 * so each processor instance owns its native engine without any locking. Settings travel on a separate path
 * (control thread -> lock-free mailbox -> picked up at the next block), so the audio path never waits for the UI.
 *
 * If the native library cannot be loaded the processor reports itself inactive (NOT_SET): audio passes through
 * untouched and SoundEngine falls back to the platform Equalizer, exactly as for an unsupported format.
 */

/** Raw JNI surface. Names are bound by the C++ side; keep in sync with jni_bridge.cpp (and bump ABI_VERSION). */
internal object NativeDspJni {
    const val ABI_VERSION = 5
    private const val TAG = "NativeDsp"

    /** True once libmixtape_dsp is loaded and its ABI matches. Never throws. */
    val available: Boolean by lazy {
        try {
            System.loadLibrary("mixtape_dsp")
            val v = nativeAbiVersion()
            if (v != ABI_VERSION) {
                Log.e(TAG, "native DSP ABI mismatch: library=$v app=$ABI_VERSION; native DSP disabled")
                false
            } else {
                true
            }
        } catch (t: Throwable) { // UnsatisfiedLinkError is an Error, not an Exception
            Log.w(TAG, "native DSP library unavailable: ${t.message}")
            false
        }
    }

    @JvmStatic external fun nativeAbiVersion(): Int
    /** [role]: 0 = full chain, 1 = front (gain + EQ), 2 = final (the one limiter). Returns 0 on failure. */
    @JvmStatic external fun nativeCreate(role: Int): Long
    @JvmStatic external fun nativeDestroy(handle: Long)
    /** [outEncoding] uses the same codes as [encoding]; 0 = same as the input. */
    @JvmStatic external fun nativePrepare(handle: Long, sampleRate: Int, channels: Int, encoding: Int, outEncoding: Int): Boolean
    @JvmStatic external fun nativeReset(handle: Long)

    /** Returns bytes written (byteCount, scaled by the output / input sample size) or a negative error code. Both buffers must be direct. */
    @JvmStatic external fun nativeProcess(
        handle: Long, input: ByteBuffer, inputOffset: Int, byteCount: Int, output: ByteBuffer
    ): Int

    /** Fills [out] with up to 12 diagnostics counters (see DspDiagnostics.NativeStats); returns how many were written. */
    @JvmStatic external fun nativeGetStats(handle: Long, out: LongArray): Int

    /** Bytes still held in the limiter's look-ahead delay (0 when bypassed). Ask at end of stream, then [nativeDrain]. */
    @JvmStatic external fun nativePendingBytes(handle: Long): Int

    /** Writes the audio still inside the look-ahead delay to the direct buffer [output]; returns bytes written or a negative error. */
    @JvmStatic external fun nativeDrain(handle: Long, output: ByteBuffer, capacity: Int): Int

    /** [bands] holds [bandCount] quads (freqHz, gainDb, q, type); type 0 = peaking, 1 = low shelf, 2 = high shelf. Any thread. */
    @JvmStatic external fun nativePublishParams(flags: Int, gainDb: Float, bands: FloatArray, bandCount: Int): Boolean
}

/**
 * Control plane: turns the sound settings + the active output + the current track's loudness gain into the engine's
 * parameters, and publishes them to the native mailbox. Runs on a background dispatcher, never on the audio thread.
 *
 * It lives at process level on purpose: when you plug in headphones while the UI is closed, the profile for the new
 * output is picked right here. The filter list is built by [EqPipeline.effective], the same function the response
 * graph uses, so what is drawn is what is applied.
 */
internal object NativeDspControl {
    private const val TAG = "NativeDsp"
    private const val FLAG_DIRECT = 1
    private const val FLAG_EQ_ENABLED = 2

    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Streams that have the front DSP stage but no final limiter (see [DspChainLink]). While > 0 nothing may be boosted. */
    private val unprotectedSinks = AtomicInteger(0)
    @Volatile private var lastInputs: PublishInputs? = null

    /** Called by [DspChainLink] when a stream gains / loses its limiter. Republishes with the matching headroom budget. */
    internal fun onUnprotectedChanged(delta: Int) {
        unprotectedSinks.updateAndGet { (it + delta).coerceAtLeast(0) }
        val last = lastInputs ?: return
        publish(last.config, last.normDb, last.kind, last.fx)
    }

    fun ensureStarted(context: Context) {
        // Route detection feeds the Kotlin gain path (active-profile preamp) too, so it must run even when the native
        // library is missing. OutputRouter.start is idempotent.
        OutputRouter.start(context)
        if (!NativeDspJni.available || !started.compareAndSet(false, true)) return
        // Publish synchronously first, so the very first audio buffer already sees the real settings.
        publish(SoundEngine.config.value, SoundEngine.trackNormalizationDb.value, OutputRouter.kind.value,
            ExperimentalAudioEngine.config.value)
        scope.launch {
            // the effects are part of the headroom budget, so their settings are an input here too
            combine(SoundEngine.config, SoundEngine.trackNormalizationDb, OutputRouter.kind, ExperimentalAudioEngine.config) { c, n, k, fx ->
                PublishInputs(c, n, k, fx)
            }.collect { publish(it.config, it.normDb, it.kind, it.fx) }
        }
    }

    private data class PublishInputs(
        val config: SoundEngine.Config, val normDb: Float, val kind: OutputKind, val fx: ExperimentalSettings
    )

    internal fun publish(
        c: SoundEngine.Config, normDb: Float, detected: OutputKind,
        fx: ExperimentalSettings = ExperimentalAudioEngine.config.value
    ) {
        lastInputs = PublishInputs(c, normDb, detected, fx)
        try {
            // The active profile is resolved ONCE, by the same function the Kotlin gain code uses (SoundEngine.effectivePreampDb).
            val routing = c.routing
            val active = SoundEngine.resolveActive(c, detected)
            val kind = active.kind
            val resolved = active.profile
            val eff = EqPipeline.effective(resolved, normDb, c.direct, c.studioClarity, c.bassPunch, c.clarityStrength)
            // Shared headroom: gain stage + loudest EQ boost + enabled effects, kept inside the final limiter's budget.
            val limiterMissing = unprotectedSinks.get() > 0
            val plan = if (eff.bypass) HeadroomPlanner.NONE else HeadroomPlanner.plan(
                eff.gainDb, HeadroomPlanner.eqPeakBoostDb(eff, EqPipeline.REFERENCE_RATE), HeadroomPlanner.effectsBoostDb(fx),
                budgetDb = if (limiterMissing) 0f else HeadroomPlanner.BUDGET_DB
            )
            val gainDb = eff.gainDb + plan.trimDb

            val n = eff.filters.size
            val bands = FloatArray(maxOf(n, 1) * 4)
            for (i in 0 until n) {
                val f = eff.filters[i]
                bands[i * 4] = f.freqHz
                bands[i * 4 + 1] = f.gainDb
                bands[i * 4 + 2] = f.q
                bands[i * 4 + 3] = f.type.code.toFloat()
            }
            var flags = 0
            if (eff.bypass) flags = flags or FLAG_DIRECT
            if (eff.eqActive) flags = flags or FLAG_EQ_ENABLED
            // Every bypass mode that is on, by its own name (Original quality is not Pure Direct / Bit-perfect).
            val bypassReason = BypassModes.labels(BypassModes.active(c.originalQuality, c.bitPerfect, c.pureDirect))
                .ifEmpty { null }
            DspDiagnostics.published = DspDiagnostics.Published(
                kind = kind,
                filterCount = n,
                gainDb = gainDb,
                headroomTrimDb = plan.trimDb,
                predictedBoostDb = plan.predictedBoostDb,
                bypass = eff.bypass,
                limiterMissing = limiterMissing,
                bypassReason = bypassReason,
                profileSource = if (routing?.devices?.containsKey(kind) == true) DspDiagnostics.ProfileSource.DEVICE_OVERRIDE
                else DspDiagnostics.ProfileSource.SHARED_FALLBACK,
                manualSelection = routing?.autoSwitch == false,
                eqActive = eff.eqActive,
                autoEqName = resolved.autoEq?.name,
                autoEqStrengthPct = (resolved.autoEqStrength * 100f + 0.5f).toInt(),
                customBands = resolved.custom?.filters()?.size ?: 0
            )
            if (com.example.BuildConfig.DEBUG) {
                // Debug only, numbers only: no track titles, device names or other personal content.
                Log.d(TAG, "publish route=$kind source=${DspDiagnostics.published?.profileSource} preamp=${active.preampDb} " +
                    "norm=$normDb gain=$gainDb headroomTrim=${plan.trimDb} bypass=${eff.bypass} " +
                    "front=${SoundEngine.frontPcmActive.value} final=${SoundEngine.finalPcmActive.value}")
            }
            if (NativeDspJni.available && !NativeDspJni.nativePublishParams(flags, gainDb, bands, n)) {
                Log.w(TAG, "native DSP rejected parameters")
            }
        } catch (t: Throwable) {
            Log.w(TAG, "publishing DSP parameters failed: ${t.message}")
        }
    }
}

/** The one place that decides which filters and gain the engine gets (shared by the publisher and the graph). */
object EqPipeline {
    /** ISO octave bands of the built-in presets, Hz. */
    val PRESET_CENTERS_HZ = floatArrayOf(31.5f, 63f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)

    /** Sample rate the strength preamp and the graph are evaluated at (the result barely depends on it). */
    const val REFERENCE_RATE = 48000

    fun effective(
        r: ResolvedEq, normalizationDb: Float, direct: Boolean, clarity: Boolean = false,
        bass: com.example.audio.eq.BassPunch = com.example.audio.eq.BassPunch.OFF,
        clarityStrength: Float = 1f
    ): EffectiveEq {
        val gains = if (r.eqEnabled) FloatArray(PRESET_CENTERS_HZ.size) { SoundEngine.gainAt(r.eqPreset, PRESET_CENTERS_HZ[it]) } else null
        val base = EffectiveEq.build(
            r.autoEq, r.autoEqStrength, r.custom, PRESET_CENTERS_HZ, gains, r.eqEnabled,
            r.preampDb, normalizationDb, direct, REFERENCE_RATE
        )
        val toned = if (clarity) base.withExtra(StudioClarity.filters(clarityStrength)) else base
        return toned.withExtra(bass.filters)
    }
}

/** Which part of the chain a [NativeDspProcessor] is. [code] is the native Role (dsp_types.h). */
enum class DspRole(internal val code: Int) {
    /** ReplayGain + preamp, then EQ / AutoEq. No limiter, no latency. Hands float to the effects behind it. */
    FRONT(1),
    /** The one limiter, last after every other effect. Reads float, writes the stream's original encoding. */
    FINAL(2)
}

/** Lets [DspRole.FINAL] restore the encoding [DspRole.FRONT] converted away from (one link per audio sink). */
class DspChainLink {
    @Volatile internal var originalEncoding: Int = C.ENCODING_INVALID
    /** The front stage (gain + EQ) is processing this stream. */
    @Volatile internal var frontActive: Boolean = false
    /** The final stage (the one limiter) is processing this stream. Also read by the effects stage. */
    @Volatile internal var finalActive: Boolean = false
    private var countedUnprotected = false

    /**
     * A stream whose front stage works but whose limiter does not could be boosted into clipping with nothing to catch
     * it. The headroom budget drops to 0 dB for as long as that is true (see [NativeDspControl.onUnprotectedChanged]).
     */
    @Synchronized internal fun refreshProtection() {
        val now = frontActive && !finalActive
        if (now == countedUnprotected) return
        countedUnprotected = now
        NativeDspControl.onUnprotectedChanged(if (now) 1 else -1)
    }
}

/**
 * Media3 audio processor backed by the native engine. Two of them sit inside ExoPlayer's audio sink:
 *
 *  - [DspRole.FRONT] right after the decoder: ReplayGain + user preamp, then EQ / AutoEq, converting the samples to
 *    32-bit float. Zero latency.
 *  - [DspRole.FINAL] after the effects and the DJ filter: the ONE limiter (4 ms look-ahead, linked detection,
 *    adaptive release), converting back to the original encoding.
 *
 * Pure Direct / bit-perfect leaves every sample value untouched (16 and 24-bit PCM survive the float round trip
 * exactly). The final stage has ONE fixed latency (the limiter's 4 ms look-ahead) in every state, bypass included, so
 * switching processing on or off never cross-fades two copies of the audio that are 4 ms apart (a comb filter). The
 * first 4 ms of a stream (and after a seek) are silence, and the last 4 ms are handed on at end of stream
 * ([onQueueEndOfStream]) so no audio is dropped.
 *
 * If the native library is unavailable both stages report themselves inactive and ExoPlayer passes the audio through.
 */
@UnstableApi
class NativeDspProcessor(
    context: Context,
    private val role: DspRole = DspRole.FRONT,
    private val link: DspChainLink = DspChainLink(),
    /** Which deck this sink belongs to: stage state is tracked per deck ([NativeStageTracker]). */
    private val deckId: Int = NativeStageTracker.DEFAULT_DECK
) : BaseAudioProcessor() {

    private val appContext: Context = context.applicationContext
    private val statsBuf = LongArray(DspDiagnostics.STAT_COUNT)
    private var buffersSinceStats = 0

    private var handle = 0L
    private var registered = false
    /** Only used if a non-direct input buffer ever arrives; grows, never shrinks, never allocated per call. */
    private var scratch: ByteBuffer? = null
    private var inBytesPerSample = 2
    private var outBytesPerSample = 2
    private var inEncodingConst = C.ENCODING_INVALID
    private var outEncodingConst = C.ENCODING_INVALID

    private fun setRegistered(active: Boolean) {
        if (registered == active) {
            publishLinkState(active)
            return
        }
        registered = active
        SoundEngine.setNativeStageActive(front = role == DspRole.FRONT, active = active, deckId = deckId)
        publishLinkState(active)
    }

    private fun publishLinkState(active: Boolean) {
        if (role == DspRole.FRONT) link.frontActive = active else link.finalActive = active
        // FRONT is configured before FINAL, so judge the chain once FINAL has answered (or when anything resets)
        if (role == DspRole.FINAL || !active) link.refreshProtection()
    }

    private fun fail(countFailure: Boolean): AudioProcessor.AudioFormat {
        releaseNative()
        setRegistered(false)
        if (role == DspRole.FRONT) {
            link.originalEncoding = C.ENCODING_INVALID
            DspDiagnostics.format = null
        }
        if (countFailure) DspDiagnostics.configureFailures.incrementAndGet()
        return AudioProcessor.AudioFormat.NOT_SET // inactive: audio passes through, never breaks playback
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val code = encodingCode(inputAudioFormat.encoding)
        if (code == 0 || inputAudioFormat.channelCount !in 1..MAX_CHANNELS || inputAudioFormat.sampleRate <= 0 ||
            !NativeDspJni.available
        ) {
            return fail(countFailure = false)
        }
        // What this stage writes. FRONT: float, so the effects behind it keep their headroom. FINAL: whatever the
        // stream was before FRONT converted it (or its own input, if FRONT is not active).
        val outEncoding = when (role) {
            DspRole.FRONT -> C.ENCODING_PCM_FLOAT
            DspRole.FINAL -> {
                val original = link.originalEncoding
                if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT && original != C.ENCODING_INVALID) original
                else inputAudioFormat.encoding
            }
        }
        val outCode = encodingCode(outEncoding)
        if (outCode == 0) return fail(countFailure = false)

        NativeDspControl.ensureStarted(appContext)
        if (handle == 0L) handle = NativeDspJni.nativeCreate(role.code)
        if (handle == 0L ||
            !NativeDspJni.nativePrepare(handle, inputAudioFormat.sampleRate, inputAudioFormat.channelCount, code, outCode)
        ) {
            return fail(countFailure = true)
        }
        inBytesPerSample = bytesPerSample(inputAudioFormat.encoding)
        outBytesPerSample = bytesPerSample(outEncoding)
        inEncodingConst = inputAudioFormat.encoding
        outEncodingConst = outEncoding
        setRegistered(true)
        if (role == DspRole.FRONT) {
            link.originalEncoding = inputAudioFormat.encoding
            SoundEngine.setStreamPcm(inputAudioFormat.sampleRate, inputAudioFormat.encoding)
            DspDiagnostics.format = DspDiagnostics.StreamFormat(
                inputAudioFormat.sampleRate, inputAudioFormat.channelCount, encodingName(inputAudioFormat.encoding)
            )
        }
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, inputAudioFormat.channelCount, outEncoding)
    }

    override fun onFlush() {
        if (handle != 0L) {
            NativeDspJni.nativeReset(handle)
            pushStats()
        }
    }

    /** Copies this stage's counters to [DspDiagnostics]; about once a second of audio, never per sample. */
    private fun pushStats() {
        val h = handle
        if (h != 0L && NativeDspJni.nativeGetStats(h, statsBuf) > 0) {
            // FRONT owns the EQ / stream counters (0..8); FINAL owns the limiter and the latency (9..11).
            if (role == DspRole.FRONT) DspDiagnostics.storeStats(statsBuf, 0, 9)
            else DspDiagnostics.storeStats(statsBuf, 9, DspDiagnostics.STAT_COUNT)
            if (com.example.BuildConfig.DEBUG) {
                // Debug only, numbers only (about once a second of audio): per-deck stage state, limiter gain reduction, USB gain.
                Log.d(
                    "DspStats",
                    "deck=$deckId role=$role framesIn=${statsBuf[0]} processed=${statsBuf[2]} " +
                        "limiterGrNow=${statsBuf[9] / 1000.0}dB limiterGrHold=${statsBuf[10] / 1000.0}dB " +
                        "usbSoftwareGain=${com.example.player.usb.UsbDirectConfig.softwareGain}"
                )
            }
        }
    }

    override fun onReset() {
        releaseNative()
        setRegistered(false)
        scratch = null
        if (role == DspRole.FRONT) link.originalEncoding = C.ENCODING_INVALID
    }

    /** The last few ms of the stream are still inside the look-ahead delay: push them out. */
    override fun onQueueEndOfStream() {
        val h = handle
        if (h == 0L) return
        val pending = NativeDspJni.nativePendingBytes(h)
        if (pending <= 0) return
        val out = replaceOutputBuffer(pending)
        val written = NativeDspJni.nativeDrain(h, out, pending)
        if (written > 0) {
            out.position(0)
            out.limit(written)
        } else {
            out.position(0)
            out.limit(0)
        }
    }

    private fun releaseNative() {
        val h = handle
        handle = 0L
        if (h != 0L) NativeDspJni.nativeDestroy(h)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        // whole frames only: the engine never converts a partial frame
        val outSize = if (inBytesPerSample == outBytesPerSample) size else (size / inBytesPerSample) * outBytesPerSample
        val out = replaceOutputBuffer(outSize)

        var src: ByteBuffer = inputBuffer
        var offset = inputBuffer.position()
        if (!inputBuffer.isDirect) {
            val s = scratchFor(size)
            s.clear()
            DspDiagnostics.scratchCopies.incrementAndGet()
            s.put(inputBuffer) // consumes the input
            s.flip()
            src = s
            offset = 0
        }

        val h = handle
        val written = if (h != 0L) NativeDspJni.nativeProcess(h, src, offset, size, out) else -1
        if (written == outSize) {
            out.position(0)
            out.limit(outSize)
        } else {
            // Native path refused (should not happen). The audio is converted in Kotlin rather than dropped or garbled:
            // PcmFallback decodes to float and encodes to the stage's output encoding, so 32-bit integer <-> float
            // (same size, different meaning) is converted too instead of copied byte for byte.
            DspDiagnostics.nativeFailures.incrementAndGet()
            out.clear()
            src.position(offset)
            val converted = PcmFallback.convert(src, size, inEncodingConst, out, outEncodingConst)
            if (converted < 0) {
                // an encoding we cannot convert: silence of the right length is safer than wrong bytes
                out.clear()
                while (out.hasRemaining()) out.put(0)
            }
            out.flip()
        }
        if (inputBuffer.isDirect) inputBuffer.position(inputBuffer.limit())
        if (++buffersSinceStats >= 32) {
            buffersSinceStats = 0
            pushStats()
        }
    }

    private fun scratchFor(size: Int): ByteBuffer {
        val current = scratch
        if (current != null && current.capacity() >= size) return current
        var cap = 4096
        while (cap < size) cap = cap shl 1
        return ByteBuffer.allocateDirect(cap).order(ByteOrder.nativeOrder()).also { scratch = it }
    }

    private fun bytesPerSample(encoding: Int): Int = when (encoding) {
        C.ENCODING_PCM_16BIT -> 2
        C.ENCODING_PCM_24BIT -> 3
        else -> 4
    }

    private fun encodingName(encoding: Int): String = when (encoding) {
        C.ENCODING_PCM_16BIT -> "16-bit PCM"
        C.ENCODING_PCM_24BIT -> "24-bit PCM"
        C.ENCODING_PCM_32BIT -> "32-bit PCM"
        C.ENCODING_PCM_FLOAT -> "32-bit float"
        else -> "encoding $encoding"
    }

    private fun encodingCode(encoding: Int): Int = when (encoding) { // values defined by PcmEncoding in dsp_types.h
        C.ENCODING_PCM_16BIT -> 1
        C.ENCODING_PCM_24BIT -> 2
        C.ENCODING_PCM_32BIT -> 3
        C.ENCODING_PCM_FLOAT -> 4
        else -> 0
    }

    private companion object {
        const val MAX_CHANNELS = 8
    }
}

/**
 * ExoPlayer renderers whose audio sink runs the release signal chain:
 *
 *   decoded PCM -> DSP FRONT (ReplayGain + preamp, EQ / AutoEq) -> effects (Spatial, Skull Crusher, Fluid Stereo)
 *               -> DJ filter (only while crossfading) -> DSP FINAL (shared headroom, the ONE limiter)
 *               -> visualizer (observes the final signal) -> AudioTrack
 */
@UnstableApi
class NativeDspRenderersFactory(
    context: android.content.Context,
    /** Optional per-deck DJ filter (crossfade filter sweep). Sits after the effects and before the final limiter. */
    private val djFilter: DjFilterAudioProcessor? = null,
    /** Identifies the deck this player belongs to (see [NativeStageTracker]); 0 for a single-deck setup. */
    private val deckId: Int = NativeStageTracker.DEFAULT_DECK
) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: android.content.Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink? {
        val link = DspChainLink()  // FRONT tells FINAL which encoding to restore
        val systemSink = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(
                listOfNotNull<AudioProcessor>(
                    NativeDspProcessor(context, DspRole.FRONT, link, deckId),
                    ExperimentalAudioProcessor(link),
                    com.example.player.StereoToolsAudioProcessor(),
                    djFilter,
                    NativeDspProcessor(context, DspRole.FINAL, link, deckId),
                    AudioVisualizerProcessor()
                ).toTypedArray()
            )
            .build()
        // Passes everything through to systemSink unless Settings > Direct USB output is on and a USB DAC is present.
        // USB direct wins when both are on; AAudio is the next choice, and both fall back to systemSink.
        return com.example.player.usb.UsbDirectAudioSink(context, com.example.player.aaudio.AAudioSink(systemSink))
    }
}
