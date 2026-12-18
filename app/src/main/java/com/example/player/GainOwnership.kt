package com.example.player

import kotlin.math.log10

/**
 * The one place that decides who applies each controller-side gain stage and by how much. Pure logic (no Android types).
 *
 * Stages covered: ReplayGain / loudness normalization, preamp, master volume, sleep fade, direct mode. Each stage has
 * exactly one owner, so a gain can never be applied twice (native DSP and player volume) or not at all.
 * Not covered here, because other code owns them: the crossfade curve and duck factor (CrossfadeEngine multiplies them
 * on top), AutoEq headroom trim (HeadroomPlanner, native), the limiter (native FINAL), the USB sink's own system-volume
 * gain (UsbDirectAudioSink multiplies the player volume this produces).
 * EBU R128: the app has no R128 measurement of its own; it uses YouTube's loudnessDb, so "R128" gain is the same
 * normalization stage here.
 *
 * [Inputs.preampDb] MUST be the ACTIVE output profile's preamp ([EffectiveOutput.effectivePreampDb]), never the shared
 * mirror in [SoundEngine.Config.preampDb] while a device profile is active.
 */
internal object GainOwnership {
    enum class Owner { NONE, NATIVE_FRONT, PLAYER, PLATFORM_EFFECT }

    data class Inputs(
        val direct: Boolean,
        val normalizationEnabled: Boolean,
        val frontActive: Boolean,
        val loudnessDb: Double?,
        val targetLufs: Int,
        val preampDb: Float,
        val masterVolume: Float,
        val sleepFade: Float,
        /**
         * PCM is going straight to the USB DAC ([com.example.player.usb.UsbDirectAudioSink] writes in front of the whole
         * DSP chain and Android's effect framework). FRONT then processes nothing, whatever its counter says, and there is
         * no way to apply a positive gain, so only attenuation (player volume) can be honoured.
         */
        val usbDirectStreaming: Boolean = false
    )

    data class Snapshot(
        val normalizationOwner: Owner,
        /** Signed ReplayGain the owner applies, in dB (0 when none, disabled or metadata is missing). */
        val normalizationDb: Float,
        val preampOwner: Owner,
        val preampDb: Float,
        /**
         * Linear factor the PLAYER volume carries for the whole fallback gain (preamp + ReplayGain, see
         * [FallbackGainPlan]). 1 while native FRONT owns the gain, in direct modes, or when the net is not negative.
         */
        val fallbackPlayerLinear: Float,
        /** Gain the platform LoudnessEnhancer must carry (0 = none). The enhancer must be set to exactly this, nothing more. */
        val fallbackEnhancerDb: Float,
        val fallbackCapped: Boolean,
        val masterLinear: Float,
        val sleepFadeLinear: Float,
        /** master * sleep fade: the controller-side volume factor that is independent of the track. */
        val masterAndPreampLinear: Float,
        /** Final player volume before crossfade / duck / USB system gain: what the deck is set to. */
        val playerVolume: Float
    ) {
        val playerVolumeDb: Float get() = toDb(playerVolume)

        fun describe(): String = "norm=${normalizationOwner}(${fmt(normalizationDb)} dB) preamp=${preampOwner}(${fmt(preampDb)} dB) " +
            "enhancer=${fmt(fallbackEnhancerDb)} dB master=${fmt(toDb(masterLinear))} dB sleep=${fmt(toDb(sleepFadeLinear))} dB " +
            "player=${fmt(playerVolumeDb)} dB (${"%.3f".format(playerVolume)})"
    }

    /** The newest snapshot, for the diagnostics screen. */
    @Volatile var last: Snapshot? = null
        private set

    /**
     * Pure (no side effects) variant used by code that only needs the numbers, such as the crossfade incoming deck
     * and tests. [snapshot] records [last] on top of it.
     */
    fun compute(i: Inputs): Snapshot {
        if (i.direct) {
            // direct modes keep the samples untouched: no stage applies anything
            return Snapshot(Owner.NONE, 0f, Owner.NONE, 0f, 1f, 0f, false, 1f, 1f, 1f, 1f)
        }
        val normDb = NormalizationPolicy.nativeGainDb(i.normalizationEnabled, i.loudnessDb, i.targetLufs)
        val master = i.masterVolume.coerceIn(0f, 1f)
        val sleep = i.sleepFade.coerceIn(0f, 1f)
        val preamp = FallbackGainPlan.sanitizeDb(i.preampDb)
        val normOwner: Owner
        val preampOwner: Owner
        val plan: FallbackGainPlan.Plan?
        if (i.frontActive && !i.usbDirectStreaming) {
            // FRONT applies ReplayGain and the preamp (both directions) on the samples; nothing is left for the player
            plan = null
            normOwner = if (i.normalizationEnabled) Owner.NATIVE_FRONT else Owner.NONE
            preampOwner = if (preamp == 0f) Owner.NONE else Owner.NATIVE_FRONT
        } else {
            plan = FallbackGainPlan.plan(preamp, normDb, positiveGainAvailable = !i.usbDirectStreaming)
            normOwner = if (i.normalizationEnabled) Owner.PLAYER else Owner.NONE
            preampOwner = when {
                preamp == 0f -> Owner.NONE
                plan.loudnessEnhancerDb > 0f -> Owner.PLATFORM_EFFECT
                else -> Owner.PLAYER
            }
        }
        val playerLinear = plan?.playerLinear ?: 1f
        val masterAndSleep = (master * sleep).coerceIn(0f, 1f)
        return Snapshot(
            normalizationOwner = normOwner,
            normalizationDb = if (normOwner == Owner.NONE) 0f else normDb,
            preampOwner = preampOwner,
            preampDb = if (preampOwner == Owner.NONE) 0f else preamp,
            fallbackPlayerLinear = playerLinear,
            fallbackEnhancerDb = plan?.loudnessEnhancerDb ?: 0f,
            fallbackCapped = plan?.capped ?: false,
            masterLinear = master,
            sleepFadeLinear = sleep,
            masterAndPreampLinear = masterAndSleep,
            playerVolume = (playerLinear * masterAndSleep).coerceIn(0f, 1f)
        )
    }

    fun snapshot(i: Inputs): Snapshot = compute(i).also { last = it }

    /**
     * Player-volume factor for the OUTGOING deck while native FRONT owns its gain during a crossfade.
     *
     * All native engines (both decks) read ONE shared parameter block, so once the new track's ReplayGain is published the
     * outgoing deck's FRONT applies THAT gain to the old track. When the published gain is higher than the old track's own,
     * the old track would be too loud for the rest of the fade; the player volume (attenuation only) takes the difference
     * off. When it is lower nothing can add the missing gain back without a boost, so the factor stays at 1.
     */
    fun outgoingFrontCompensationLinear(outgoingNormDb: Float, publishedNormDb: Float): Float {
        val a = FallbackGainPlan.sanitizeDb(outgoingNormDb)
        val b = FallbackGainPlan.sanitizeDb(publishedNormDb)
        val excess = b - a
        if (excess <= 0f) return 1f
        return Math.pow(10.0, -excess / 20.0).toFloat().coerceIn(FallbackGainPlan.MIN_PLAYER_LINEAR, 1f)
    }

    private fun toDb(linear: Float): Float = if (linear <= 0f) -120f else (20.0 * log10(linear.toDouble())).toFloat()
    private fun fmt(db: Float) = "%+.2f".format(db)
}
