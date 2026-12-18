package com.example.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.audio.eq.SafetyLimiter
import com.example.data.model.ExperimentalSettings
import com.example.player.dsp.DspChainLink
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Real-time double-precision PCM DSP processor inside ExoPlayer's [DefaultAudioSink] for:
 *
 * 1. **3D Spatial Audio (Live Adjustable Spatial Width)**:
 *    - Keeps sub-bass (< 140 Hz) tight and centered while expanding mid/high stereo width
 *      proportionally to `spatialWidth` (0.0 .. 1.0)
 *    - Adds warm damped cross-channel early reflections (7.5 ms / 12.5 ms / 19 ms)
 *
 * 2. **Skull Crusher (Live Adjustable Bass Boost + Crisp Vocals & Instruments)**:
 *    - 6-band parametric EQ: sub-bass low-shelf (55 Hz), kick punch (95 Hz), 280 Hz mud-cut,
 *      2.6 kHz vocal clarity, 6.5 kHz instrumental crispness, and 11.5 kHz air
 *
 * 3. **Fluid Stereo**, two independent modes:
 *    - **Tilt Motion**: smooth per-sample stereo balance controlled by [ExperimentalAudioEngine.fluidStereoPan]
 *      (-1.0 = left, 0.0 = center, +1.0 = right), gliding smoothly without zipper noise.
 *    - **3D Fluid** (default, no sensor): the stereo image is rendered as two virtual speakers that flow
 *      around the listener's head on a smooth [FluidOrbit] path. Each virtual speaker gets a spherical-head
 *      binaural model: interaural time difference (fractional delay), head-shadow low-pass on the far ear,
 *      level difference, and a darkening cue when the sound passes behind. Sub-bass (< 140 Hz) stays put.
 *    - Fully independent of 3D Spatial Audio and Skull Crusher.
 */
@UnstableApi
class ExperimentalAudioProcessor(
    /**
     * The chain this stage sits in. While its final limiter is not running (native library missing, or its stage could
     * not be configured) the effects are guarded by a small [SafetyLimiter] so they cannot hard-clip. Null counts as
     * "no limiter behind me".
     */
    private val link: DspChainLink? = null
) : BaseAudioProcessor() {

    private var safety: SafetyLimiter? = null
    private var appliedDirect = false

    private var channels = 0
    private var sampleRate = 0
    private var encoding = C.ENCODING_INVALID

    private var appliedSettings: ExperimentalSettings? = null
    private var fluidStereoActive = false // Tilt Motion
    private var fluid3dActive = false      // 3D Fluid
    private var spatialActive = false
    private var skullActive = false

    // Per-sample smoothed pan for click-free Fluid Stereo balance
    private var currentPan = 0.0
    private var panSmoothCoef = 0.002

    // 3D Fluid state: two virtual speakers (L, R) orbiting the head
    private val orbit = FluidOrbit()
    private var fluid3dSpeed = 0.5f
    private var fluid3dAmount = 0.6f
    private var fsWet = 0.0
    private var fsWetCoef = 0.0
    private var fsSmooth = 0.0
    private var fsBackAlpha = 0.0
    private var fsPos = 0
    private var fsCtrl = 0
    private var fsPrimed = false
    private var fsAzimuth = 0.0
    private val fsBassLp = DoubleArray(2)
    private val fsBackLp = DoubleArray(2)
    private val fsRing = Array(2) { DoubleArray(FS_RING) }
    private val fsEarLp = Array(2) { DoubleArray(2) } // [speaker][0 = left ear, 1 = right ear]
    // per speaker: 0 delayL, 1 delayR (samples), 2 alphaL, 3 alphaR, 4 gainL, 5 gainR, 6 backDarken
    private val fsTarget = Array(2) { DoubleArray(FS_PARAMS) }
    private val fsCurrent = Array(2) { DoubleArray(FS_PARAMS) }

    // Live 3D Spatial parameters
    private var spatialMidGain = 0.96
    private var spatialSideGain = 1.60
    private var spatialReflectionWet = 0.20

    // 6-stage Skull Crusher biquad filters (Transposed Direct Form II)
    private val filterCount = 6
    private val b0 = DoubleArray(filterCount)
    private val b1 = DoubleArray(filterCount)
    private val b2 = DoubleArray(filterCount)
    private val a1 = DoubleArray(filterCount)
    private val a2 = DoubleArray(filterCount)
    private val z1 = Array(filterCount) { DoubleArray(MAX_CHANNELS) }
    private val z2 = Array(filterCount) { DoubleArray(MAX_CHANNELS) }

    // Skull Crusher's own level compensation (see skullTrimDb). There is NO limiter in this processor: peaks are the
    // job of the one final limiter at the end of the chain, and this stage works in float so nothing clips before it.
    private var inputTrim = 1.0

    // 3D Spatial Audio state (stereo)
    private var bassSplitAlpha = 0.0
    private var lowPassL = 0.0
    private var lowPassR = 0.0
    private var dampL = 0.0
    private var dampR = 0.0
    private var dampAlpha = 0.0

    // Delay ring buffer for early reflections (up to 40 ms at 192 kHz -> 8192 power-of-2)
    private val delayMask = 8191
    private val delayL = DoubleArray(8192)
    private val delayR = DoubleArray(8192)
    private var delayWritePos = 0
    private var tap1Samples = 360
    private var tap2Samples = 600
    private var tap3Samples = 912

    private val frame = DoubleArray(MAX_CHANNELS)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val supported = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> true
            else -> false
        }
        if (!supported || inputAudioFormat.channelCount !in 1..MAX_CHANNELS || inputAudioFormat.sampleRate <= 0) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        channels = inputAudioFormat.channelCount
        sampleRate = inputAudioFormat.sampleRate
        encoding = inputAudioFormat.encoding

        panSmoothCoef = 1.0 - exp(-1.0 / (0.015 * sampleRate)) // 15 ms per-sample glide
        bassSplitAlpha = 1.0 - exp(-2.0 * PI * 140.0 / sampleRate)
        dampAlpha = 1.0 - exp(-2.0 * PI * 3800.0 / sampleRate)
        fsWetCoef = 1.0 - exp(-1.0 / (0.050 * sampleRate))   // 50 ms fade in / out of the 3D Fluid effect
        fsSmooth = 1.0 - exp(-1.0 / (0.006 * sampleRate))    // 6 ms parameter glide
        fsBackAlpha = 1.0 - exp(-2.0 * PI * 4500.0 / sampleRate)

        tap1Samples = (sampleRate * 0.0075).roundToInt().coerceIn(32, 4000)
        tap2Samples = (sampleRate * 0.0125).roundToInt().coerceIn(48, 5000)
        tap3Samples = (sampleRate * 0.0190).roundToInt().coerceIn(64, 7000)

        appliedSettings = null
        safety = SafetyLimiter(sampleRate)
        clearState()
        return inputAudioFormat
    }

    override fun onFlush() {
        clearState()
    }

    override fun onReset() {
        clearState()
        channels = 0
        sampleRate = 0
        encoding = C.ENCODING_INVALID
        appliedSettings = null
    }

    private fun clearState() {
        safety?.reset()
        for (i in 0 until filterCount) {
            z1[i].fill(0.0)
            z2[i].fill(0.0)
        }
        currentPan = 0.0
        lowPassL = 0.0
        lowPassR = 0.0
        dampL = 0.0
        dampR = 0.0
        delayL.fill(0.0)
        delayR.fill(0.0)
        delayWritePos = 0
        fsBassLp.fill(0.0)
        fsBackLp.fill(0.0)
        for (i in 0..1) {
            fsRing[i].fill(0.0)
            fsEarLp[i].fill(0.0)
        }
        fsPos = 0
        fsCtrl = 0
        fsWet = 0.0
        fsPrimed = false
        orbit.reset()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return

        refreshIfNeeded()

        val out = replaceOutputBuffer(size)
        if (appliedDirect || (!skullActive && !spatialActive && !fluidStereoActive && !fluid3dActive && fsWet < 1e-3 && abs(currentPan) < 1e-4)) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val bytesPerSample = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            else -> 4
        }
        // The native limiter behind this stage catches every over. Without it (library missing / stage failed) guard here.
        val guard = if (link?.finalActive == true) null else safety
        val frameCount = size / (bytesPerSample * channels)
        val targetPan = if (fluidStereoActive) {
            ExperimentalAudioEngine.fluidStereoPan.coerceIn(-1f, 1f).toDouble()
        } else {
            0.0
        }

        for (f in 0 until frameCount) {
            for (c in 0 until channels) {
                frame[c] = readSample(inputBuffer)
            }

            // Stage 1: 3D Spatial Audio DSP (Stereo headphones)
            if (spatialActive && channels >= 2) {
                val l = frame[0]
                val r = frame[1]

                lowPassL += bassSplitAlpha * (l - lowPassL)
                lowPassR += bassSplitAlpha * (r - lowPassR)
                val bassMono = 0.5 * (lowPassL + lowPassR)

                val hiL = l - lowPassL
                val hiR = r - lowPassR

                val mid = 0.5 * (hiL + hiR)
                val side = 0.5 * (hiL - hiR)
                val widenedL = bassMono + mid * spatialMidGain + side * spatialSideGain
                val widenedR = bassMono + mid * spatialMidGain - side * spatialSideGain

                delayL[delayWritePos] = hiL
                delayR[delayWritePos] = hiR

                val reflFromR = delayR[(delayWritePos - tap1Samples) and delayMask] * 0.55 +
                    delayR[(delayWritePos - tap3Samples) and delayMask] * 0.30
                val reflFromL = delayL[(delayWritePos - tap2Samples) and delayMask] * 0.55 +
                    delayL[(delayWritePos - tap3Samples) and delayMask] * 0.30

                delayWritePos = (delayWritePos + 1) and delayMask

                dampL += dampAlpha * (reflFromR - dampL)
                dampR += dampAlpha * (reflFromL - dampR)

                frame[0] = widenedL + dampL * spatialReflectionWet
                frame[1] = widenedR + dampR * spatialReflectionWet
            }

            // Stage 2: Skull Crusher DSP (Live Bass Boost + Mud-Cut + Crisp Vocals & Highs)
            if (skullActive) {
                for (c in 0 until channels) {
                    var x = frame[c] * inputTrim
                    for (i in 0 until filterCount) {
                        val y = b0[i] * x + z1[i][c]
                        z1[i][c] = b1[i] * x - a1[i] * y + z2[i][c]
                        z2[i][c] = b2[i] * x - a2[i] * y
                        x = y
                    }
                    frame[c] = x
                }
            }

            // Stage 3: Fluid Stereo Motion-Reactive Panning (Smooth stereo balance)
            if ((fluidStereoActive || abs(currentPan) > 1e-4) && channels >= 2) {
                currentPan += panSmoothCoef * (targetPan - currentPan)
                val pan = currentPan.coerceIn(-1.0, 1.0)
                // Smooth cosine balance: full 1.0/1.0 at center, glides smoothly to 0.0 on opposite ear at ±1.0
                val leftGain = if (pan > 0.0) cos(pan * (PI / 2.0)) else 1.0
                val rightGain = if (pan < 0.0) cos(-pan * (PI / 2.0)) else 1.0
                frame[0] *= leftGain
                frame[1] *= rightGain
            }

            // Stage 3b: 3D Fluid. The mix flows around the head on a smooth organic path (no sensor needed)
            if ((fluid3dActive || fsWet > 1e-3) && channels >= 2) {
                renderFluid3d()
            }

            // Normally no limiting here: the final limiter after the DJ filter sees the whole processed signal.
            // Only when that limiter is not running does the safety limiter keep the effects from clipping.
            guard?.processFrame(frame, channels)
            for (c in 0 until channels) writeSample(out, frame[c])
        }

        while (inputBuffer.hasRemaining()) out.put(inputBuffer.get())
        out.flip()

        if (fluid3dActive) {
            ExperimentalAudioEngine.fluidOrbitAzimuth = fsAzimuth.toFloat()
            ExperimentalAudioEngine.fluidOrbitUpdatedNanos = System.nanoTime()
        }
    }

    /** Re-aims the two virtual speakers. Called every [FS_CONTROL] frames; per-sample smoothing hides the steps. */
    private fun updateFluid3dTargets() {
        orbit.advance(FS_CONTROL.toDouble() / sampleRate, fluid3dSpeed)
        val phi = orbit.azimuth(fluid3dAmount)
        fsAzimuth = phi
        for (s in 0..1) {
            val az = (if (s == 0) -SPEAKER_ANGLE else SPEAKER_ANGLE) + phi
            val lat = sin(az)            // +1 = hard right, -1 = hard left
            val front = cos(az)          // +1 = in front, -1 = behind
            val absLat = abs(lat)
            val beta = asin(lat.coerceIn(-1.0, 1.0))
            val itdSamples = HEAD_RADIUS_OVER_C * (beta + sin(beta)) * sampleRate // Woodworth model, + = right
            val fcFar = min(20000.0 * (1800.0 / 20000.0).pow(absLat), sampleRate * 0.45)
            val aFar = 1.0 - exp(-2.0 * PI * fcFar / sampleRate)
            val near = 1.0 + 0.22 * absLat
            val far = 1.0 - 0.32 * absLat
            val t = fsTarget[s]
            t[0] = max(0.0, itdSamples)
            t[1] = max(0.0, -itdSamples)
            t[2] = if (lat > 0.0) aFar else 1.0
            t[3] = if (lat < 0.0) aFar else 1.0
            t[4] = if (lat > 0.0) far else near
            t[5] = if (lat > 0.0) near else far
            t[6] = 0.45 * max(0.0, -front)
        }
        if (!fsPrimed) {
            for (s in 0..1) fsTarget[s].copyInto(fsCurrent[s])
            fsPrimed = true
        }
    }

    private fun renderFluid3d() {
        fsWet += ((if (fluid3dActive) 1.0 else 0.0) - fsWet) * fsWetCoef
        if (fsWet < 1e-3 && !fluid3dActive) {
            fsPrimed = false
            return
        }
        if (fsCtrl == 0 || !fsPrimed) updateFluid3dTargets()
        fsCtrl = (fsCtrl + 1) and (FS_CONTROL - 1)

        fsBassLp[0] += bassSplitAlpha * (frame[0] - fsBassLp[0])
        fsBassLp[1] += bassSplitAlpha * (frame[1] - fsBassLp[1])
        val hi0 = frame[0] - fsBassLp[0]
        val hi1 = frame[1] - fsBassLp[1]

        var earL = 0.0
        var earR = 0.0
        for (s in 0..1) {
            val cur = fsCurrent[s]
            val tgt = fsTarget[s]
            for (i in 0 until FS_PARAMS) cur[i] += (tgt[i] - cur[i]) * fsSmooth

            val x = if (s == 0) hi0 else hi1
            fsBackLp[s] += fsBackAlpha * (x - fsBackLp[s])
            val xb = x - cur[6] * (x - fsBackLp[s])  // sound behind the head loses some top end

            val ring = fsRing[s]
            ring[fsPos] = xb
            val dl = readFractional(ring, fsPos - cur[0])
            val dr = readFractional(ring, fsPos - cur[1])
            val lp = fsEarLp[s]
            lp[0] += cur[2] * (dl - lp[0])          // head shadow on the far ear
            lp[1] += cur[3] * (dr - lp[1])
            earL += lp[0] * cur[4]
            earR += lp[1] * cur[5]
        }
        fsPos = (fsPos + 1) and FS_MASK

        val outL = fsBassLp[0] + earL * FS_LEVEL
        val outR = fsBassLp[1] + earR * FS_LEVEL
        frame[0] += (outL - frame[0]) * fsWet
        frame[1] += (outR - frame[1]) * fsWet
    }

    private fun readFractional(ring: DoubleArray, pos: Double): Double {
        val i0 = floor(pos).toInt()
        val fr = pos - i0
        return ring[i0 and FS_MASK] * (1.0 - fr) + ring[(i0 + 1) and FS_MASK] * fr
    }

    private fun refreshIfNeeded() {
        val cfg = ExperimentalAudioEngine.config.value
        // Pure Direct, Bit-perfect and Original quality promise an untouched signal: no effect may run in them.
        val direct = SoundEngine.config.value.direct
        if (cfg == appliedSettings && direct == appliedDirect) return
        val wasDirect = appliedDirect
        appliedSettings = cfg
        appliedDirect = direct
        if (direct && !wasDirect) {
            // Drop any lingering spatial / fluid tail immediately so direct modes pass samples untouched.
            clearState()
        }

        fluidStereoActive = cfg.isFluidTiltActive && !direct
        fluid3dActive = cfg.isFluid3dActive && !direct
        fluid3dSpeed = cfg.fluidFlowSpeed
        fluid3dAmount = cfg.fluidStereoIntensity.maxPan
        spatialActive = cfg.isSpatialAudioActive && !direct
        skullActive = cfg.isSkullCrusherActive && !direct

        if (spatialActive) {
            val w = cfg.spatialWidth.coerceIn(0f, 1f).toDouble()
            spatialMidGain = 1.00 - 0.08 * w
            spatialSideGain = spatialSideGainFor(w)
            spatialReflectionWet = 0.06 + 0.22 * w
        }

        if (skullActive && sampleRate > 0) {
            configureSkullCrusherFilters(cfg.skullCrusherBassLevel.coerceIn(0f, 1f).toDouble())
        }
    }

    private fun configureSkullCrusherFilters(level: Double) {
        val subDb = skullSubBoostDb(level)
        val kickDb = 2.0 + 6.5 * level
        val mudCutDb = -1.5 - 3.0 * level
        val vocalDb = 2.0 + 3.5 * level
        val crispDb = 2.0 + 3.5 * level
        val airDb = 1.5 + 3.0 * level
        inputTrim = 10.0.pow(-skullTrimDb(level) / 20.0)

        setLowShelf(0, 55.0, 0.72, subDb)
        setPeaking(1, 95.0, 1.10, kickDb)
        setPeaking(2, 280.0, 1.20, mudCutDb)
        setPeaking(3, 2600.0, 1.15, vocalDb)
        setPeaking(4, 6500.0, 1.10, crispDb)
        setHighShelf(5, 11500.0, 0.75, airDb)
    }

    private fun setPeaking(idx: Int, freqHz: Double, q: Double, gainDb: Double) {
        val f = freqHz.coerceAtMost(sampleRate * 0.45)
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * f / sampleRate
        val alpha = sin(w0) / (2.0 * q)
        val cw = cos(w0)
        val norm = 1.0 + alpha / a
        b0[idx] = (1.0 + alpha * a) / norm
        b1[idx] = (-2.0 * cw) / norm
        b2[idx] = (1.0 - alpha * a) / norm
        a1[idx] = (-2.0 * cw) / norm
        a2[idx] = (1.0 - alpha / a) / norm
    }

    private fun setLowShelf(idx: Int, freqHz: Double, q: Double, gainDb: Double) {
        val f = freqHz.coerceAtMost(sampleRate * 0.45)
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * f / sampleRate
        val cw = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
        val norm = (a + 1.0) + (a - 1.0) * cw + twoSqrtAAlpha
        b0[idx] = (a * ((a + 1.0) - (a - 1.0) * cw + twoSqrtAAlpha)) / norm
        b1[idx] = (2.0 * a * ((a - 1.0) - (a + 1.0) * cw)) / norm
        b2[idx] = (a * ((a + 1.0) - (a - 1.0) * cw - twoSqrtAAlpha)) / norm
        a1[idx] = (-2.0 * ((a - 1.0) + (a + 1.0) * cw)) / norm
        a2[idx] = ((a + 1.0) + (a - 1.0) * cw - twoSqrtAAlpha) / norm
    }

    private fun setHighShelf(idx: Int, freqHz: Double, q: Double, gainDb: Double) {
        val f = freqHz.coerceAtMost(sampleRate * 0.45)
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * f / sampleRate
        val cw = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
        val norm = (a + 1.0) - (a - 1.0) * cw + twoSqrtAAlpha
        b0[idx] = (a * ((a + 1.0) + (a - 1.0) * cw + twoSqrtAAlpha)) / norm
        b1[idx] = (-2.0 * a * ((a - 1.0) + (a + 1.0) * cw)) / norm
        b2[idx] = (a * ((a + 1.0) + (a - 1.0) * cw - twoSqrtAAlpha)) / norm
        a1[idx] = (2.0 * ((a - 1.0) - (a + 1.0) * cw)) / norm
        a2[idx] = ((a + 1.0) - (a - 1.0) * cw - twoSqrtAAlpha) / norm
    }

    private fun readSample(buf: ByteBuffer): Double = when (encoding) {
        C.ENCODING_PCM_16BIT -> buf.short / 32768.0
        C.ENCODING_PCM_24BIT -> {
            val lo = buf.get().toInt() and 0xFF
            val mid = buf.get().toInt() and 0xFF
            val hi = buf.get().toInt()
            ((hi shl 16) or (mid shl 8) or lo) / 8388608.0
        }
        C.ENCODING_PCM_32BIT -> buf.int / 2147483648.0
        else -> buf.float.toDouble()
    }

    private fun writeSample(buf: ByteBuffer, v: Double) {
        when (encoding) {
            C.ENCODING_PCM_16BIT -> buf.putShort((v * 32768.0).roundToInt().coerceIn(-32768, 32767).toShort())
            C.ENCODING_PCM_24BIT -> {
                val s = (v * 8388608.0).roundToInt().coerceIn(-8388608, 8388607)
                buf.put((s and 0xFF).toByte())
                buf.put(((s shr 8) and 0xFF).toByte())
                buf.put(((s shr 16) and 0xFF).toByte())
            }
            C.ENCODING_PCM_32BIT -> buf.putInt((v * 2147483648.0).coerceIn(-2147483648.0, 2147483647.0).toLong().toInt())
            else -> buf.putFloat(v.toFloat())
        }
    }

    companion object {
        /** Skull Crusher's strongest boost (the 55 Hz shelf) and its built-in level compensation, for [level] 0..1. */
        internal fun skullSubBoostDb(level: Double): Double = 3.5 + 13.0 * level
        internal fun skullTrimDb(level: Double): Double = 2.0 + 4.5 * level
        /** Gain applied to the side (L-R) signal by 3D Spatial Audio at width [w] 0..1. */
        internal fun spatialSideGainFor(w: Double): Double = 1.05 + 0.85 * w

        private const val MAX_CHANNELS = 8

        // 3D Fluid
        private const val FS_RING = 256                 // > 0.66 ms at 192 kHz
        private const val FS_MASK = FS_RING - 1
        private const val FS_CONTROL = 16               // frames between virtual-speaker updates (power of 2)
        private const val FS_PARAMS = 7
        private const val FS_LEVEL = 0.62               // keeps the loudness close to the dry mix
        private val SPEAKER_ANGLE = Math.toRadians(35.0) // virtual speakers sit at +-35 degrees
        private const val HEAD_RADIUS_OVER_C = 0.0875 / 343.0
    }
}
