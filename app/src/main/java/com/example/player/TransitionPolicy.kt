package com.example.player

/**
 * Pure decision helpers for track transitions and error retries, kept free of Android types so they are unit-testable.
 */
internal object TransitionPolicy {
    /** A Dolby bitstream cannot be mixed, so any transition touching an Atmos module is never an overlap crossfade. */
    fun involvesAtmos(activeModuleId: String?, preloadedModuleId: String?, atmosModuleId: String): Boolean =
        activeModuleId == atmosModuleId || preloadedModuleId == atmosModuleId

    /**
     * Whether the next transition will be an overlap crossfade. When this is false the next item must be queued for
     * gapless playback instead, so the two decisions must stay in lockstep with the guard in the overlap trigger.
     */
    fun isCrossfadeEligible(
        crossfadeMs: Long,
        directMode: Boolean,
        usbDirectEngaged: Boolean,
        repeatOne: Boolean,
        activeModuleId: String?,
        preloadedModuleId: String?,
        atmosModuleId: String
    ): Boolean =
        crossfadeMs > 0L && !directMode && !usbDirectEngaged && !repeatOne &&
            !involvesAtmos(activeModuleId, preloadedModuleId, atmosModuleId)

    /**
     * Whether a delayed error-retry may restart playback. The player keeps playWhenReady through an error, so a false
     * value means the user (or audio focus) paused while the retry was backing off and it must not start audio.
     */
    fun shouldResumeAfterRetry(sameTrackAndGeneration: Boolean, playWhenReady: Boolean): Boolean =
        sameTrackAndGeneration && playWhenReady
}
