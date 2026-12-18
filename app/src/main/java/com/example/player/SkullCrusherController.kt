package com.example.player

import kotlin.math.roundToInt

/**
 * Optional hardware BassBoost assist paired with [ExperimentalAudioProcessor]'s double-precision PCM Skull Crusher DSP.
 * Scales smoothly with the live Bass Boost slider.
 *
 * It never creates a BassBoost itself: it only REQUESTS one from [PlatformEffectRegistry], which owns the single
 * instance per audio session and arbitrates against the EQ preset's own bass assist ([BassBoostArbiter]). That is what
 * keeps Skull Crusher from duplicating, stealing or leaking the session effect, and it leaves SoundEngine's Equalizer
 * and LoudnessEnhancer untouched (Skull Crusher owns no gain).
 */
class SkullCrusherController {

    private val requested = HashSet<Int>()

    /** Sessions of every deck that exists (two while crossfading). Pass an empty set or enabled = false to withdraw. */
    fun apply(audioSessionIds: Set<Int>, enabled: Boolean, bassLevel: Float) {
        val wanted = if (enabled) audioSessionIds.filter { it != 0 && it != -1 }.toSet() else emptySet()
        for (gone in requested - wanted) PlatformEffectRegistry.release(gone, PlatformEffectRegistry.HOLDER_SKULL)
        requested.retainAll(wanted)
        val strength = strengthFor(bassLevel)
        for (sid in wanted) {
            PlatformEffectRegistry.requestBass(sid, PlatformEffectRegistry.HOLDER_SKULL, BassBoostArbiter.Owner.SKULL_CRUSHER, strength)
            requested += sid
        }
    }

    fun release() {
        for (sid in requested) PlatformEffectRegistry.release(sid, PlatformEffectRegistry.HOLDER_SKULL)
        requested.clear()
    }

    companion object {
        internal fun strengthFor(bassLevel: Float): Int = (150 + 550 * bassLevel.coerceIn(0f, 1f)).roundToInt()
    }
}
