package com.example.player

/**
 * Coordinates Android audio-focus transitions without holding focus while paused:
 * - Explicit pauses (UI button, notification pause, stop, task removal) abandon focus immediately so other
 *   apps can play cleanly.
 * - Transient interruptions (phone calls, navigation prompts) keep the focus registration alive so
 *   a subsequent `AUDIOFOCUS_GAIN` automatically resumes if Mixtape was playing beforehand.
 * - Permanent loss clears auto-resume state and abandons focus.
 *
 * Kept pure Kotlin so every focus transition is directly unit-testable off-device.
 */
internal class AudioFocusCoordinator {
    enum class RequestResult { GRANTED, DELAYED, FAILED }

    @Volatile var hasFocus: Boolean = false
        private set

    @Volatile var resumeOnFocusGain: Boolean = false
        private set

    fun requestFocus(platformRequest: () -> RequestResult): Boolean {
        if (hasFocus) return true
        return when (platformRequest()) {
            RequestResult.GRANTED -> {
                hasFocus = true
                true
            }
            RequestResult.DELAYED -> {
                hasFocus = false
                resumeOnFocusGain = true
                false
            }
            RequestResult.FAILED -> {
                hasFocus = false
                false
            }
        }
    }

    fun onExplicitPause(abandonPlatformFocus: () -> Unit) {
        // A delayed request is still registered with the platform: abandon it too, or it grants focus later.
        val registered = hasFocus || resumeOnFocusGain
        resumeOnFocusGain = false
        hasFocus = false
        if (registered) abandonPlatformFocus()
    }

    fun onTransientFocusLoss(wasPlaying: Boolean) {
        resumeOnFocusGain = resumeOnFocusGain || wasPlaying
        hasFocus = false
    }

    fun onPermanentFocusLoss(abandonPlatformFocus: () -> Unit) {
        resumeOnFocusGain = false
        hasFocus = false
        abandonPlatformFocus()
    }

    /** Returns true when playback should automatically resume because it was interrupted transiently. */
    fun onFocusGain(): Boolean {
        hasFocus = true
        val resume = resumeOnFocusGain
        resumeOnFocusGain = false
        return resume
    }
}
