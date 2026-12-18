package com.example.player

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.util.Log

/**
 * The only place that creates platform audio effects. One Equalizer, one BassBoost and one LoudnessEnhancer per audio
 * session at most, however many features ask for them (SoundEngine's fallback chain, Skull Crusher's bass assist),
 * because a second instance of the same effect type on a session is denied control by Android and fights the first.
 * Instances are updated in place (no release/recreate) so a setting change never opens a gap in the sound.
 */
internal object PlatformEffectRegistry {
    private const val TAG = "PlatformEffects"

    private class Entry {
        var equalizer: Equalizer? = null
        var eqKey: String? = null
        var bassBoost: BassBoost? = null
        var bassStrength: Int = -1
        var loudness: LoudnessEnhancer? = null
        var loudnessMb: Int = -1
        val bassRequests = HashMap<BassBoostArbiter.Owner, Int>()
        val holders = HashSet<String>()
    }

    private val entries = HashMap<Int, Entry>()

    @Synchronized
    fun entryCount(): Int = entries.size

    /**
     * Makes the session's Equalizer match [bandLevelsMb] (null = no Equalizer) and its LoudnessEnhancer match [enhancerMb]
     * (0 = none). [key] identifies the band set so an unchanged equalizer is left alone.
     */
    @Synchronized
    fun applyEqAndGain(sessionId: Int, holder: String, eqKey: String?, bandLevels: ((Equalizer) -> Unit)?, enhancerMb: Int) {
        val e = entries.getOrPut(sessionId) { Entry() }
        e.holders += holder
        runCatching {
            if (bandLevels == null) {
                e.equalizer?.let { runCatching { it.release() } }
                e.equalizer = null; e.eqKey = null
            } else if (e.equalizer == null || e.eqKey != eqKey) {
                val eq = e.equalizer ?: Equalizer(0, sessionId)
                bandLevels(eq)
                eq.setEnabled(true)
                e.equalizer = eq; e.eqKey = eqKey
            }
        }.onFailure { Log.w(TAG, "Equalizer unavailable: ${it.message}"); dropEqualizer(e) }
        runCatching {
            if (enhancerMb <= 0) {
                e.loudness?.let { runCatching { it.release() } }
                e.loudness = null; e.loudnessMb = -1
            } else if (e.loudnessMb != enhancerMb) {
                val le = e.loudness ?: LoudnessEnhancer(sessionId)
                le.setTargetGain(enhancerMb)
                le.setEnabled(true)
                e.loudness = le; e.loudnessMb = enhancerMb
            }
        }.onFailure { Log.w(TAG, "Loudness enhancer unavailable: ${it.message}"); dropLoudness(e) }
        pruneIfEmpty(sessionId, e)
    }

    /** One owner's BassBoost request for a session (strength <= 0 withdraws it). The arbiter picks the single winner. */
    @Synchronized
    fun requestBass(sessionId: Int, holder: String, owner: BassBoostArbiter.Owner, strength: Int) {
        val e = entries.getOrPut(sessionId) { Entry() }
        e.holders += holder
        if (strength > 0) e.bassRequests[owner] = strength else e.bassRequests.remove(owner)
        applyBassTarget(sessionId, e)
        pruneIfEmpty(sessionId, e)
    }

    /** [holder] no longer needs the session. The effects are released only when no holder is left. */
    @Synchronized
    fun release(sessionId: Int, holder: String) {
        val e = entries[sessionId] ?: return
        e.holders -= holder
        when (holder) {
            HOLDER_SOUND -> {
                dropEqualizer(e); dropLoudness(e)
                e.bassRequests.remove(BassBoostArbiter.Owner.PRESET)
            }
            HOLDER_SKULL -> e.bassRequests.remove(BassBoostArbiter.Owner.SKULL_CRUSHER)
        }
        if (e.holders.isEmpty()) {
            dropBass(e); entries.remove(sessionId)
        } else {
            applyBassTarget(sessionId, e)
        }
    }

    @Synchronized
    fun releaseAll() {
        entries.values.forEach { dropEqualizer(it); dropLoudness(it); dropBass(it) }
        entries.clear()
    }

    /** Brings the session's single BassBoost to the arbiter's current winner (creates, retunes or releases it). */
    private fun applyBassTarget(sessionId: Int, e: Entry) {
        val target = BassBoostArbiter.resolve(e.bassRequests)
        runCatching {
            if (target <= 0) {
                e.bassBoost?.let { runCatching { it.release() } }
                e.bassBoost = null; e.bassStrength = -1
            } else {
                val bb = e.bassBoost ?: BassBoost(0, sessionId)
                if (bb.strengthSupported) {
                    if (e.bassStrength != target) bb.setStrength(target.toShort())
                    if (!bb.enabled) bb.setEnabled(true)
                    e.bassBoost = bb; e.bassStrength = target
                } else {
                    bb.release(); e.bassBoost = null; e.bassStrength = -1
                }
            }
        }.onFailure { Log.w(TAG, "BassBoost unavailable: ${it.message}"); dropBass(e) }
    }

    private fun pruneIfEmpty(sessionId: Int, e: Entry) {
        if (e.equalizer == null && e.loudness == null && e.bassBoost == null && e.holders.isEmpty()) entries.remove(sessionId)
    }

    private fun dropEqualizer(e: Entry) { runCatching { e.equalizer?.release() }; e.equalizer = null; e.eqKey = null }
    private fun dropLoudness(e: Entry) { runCatching { e.loudness?.release() }; e.loudness = null; e.loudnessMb = -1 }
    private fun dropBass(e: Entry) { runCatching { e.bassBoost?.release() }; e.bassBoost = null; e.bassStrength = -1 }

    const val HOLDER_SOUND = "sound"
    const val HOLDER_SKULL = "skull"
}
