package com.example.audio.eq;

/**
 * Gain policy for the fallback path (platform Equalizer / LoudnessEnhancer), used when the native DSP is not
 * processing the stream. That path has no limiter of Mixtape's own, so a large positive gain (the default preamp is
 * +12 dB) would clip mastered music. Positive gain is capped here instead.
 *
 * The cap is a conservative engineering choice, not a measured threshold. It is a single constant so it can be tuned.
 */
public final class FallbackGain {
    private FallbackGain() {}

    /** Most positive gain (dB) applied while no Mixtape limiter is in the chain. */
    public static final float MAX_UNPROTECTED_GAIN_DB = 6f;

    /** Gain to actually use on the fallback path: NaN becomes 0, positive gain is capped, negative gain is untouched. */
    public static float capDb(float requestedDb) {
        if (Float.isNaN(requestedDb)) return 0f;
        return Math.min(requestedDb, MAX_UNPROTECTED_GAIN_DB);
    }

    public static boolean wasCapped(float requestedDb) {
        return !Float.isNaN(requestedDb) && requestedDb > MAX_UNPROTECTED_GAIN_DB;
    }
}
