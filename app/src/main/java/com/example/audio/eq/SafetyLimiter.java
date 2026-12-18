package com.example.audio.eq;

/**
 * A minimal sample-peak safety limiter for the one situation where the native final limiter is absent (the native
 * library failed to load, or its FINAL stage could not be configured) while the in-app effects are still raising the
 * level. Without it those effects hard-clip at the encoder.
 *
 * Deliberately simple: no look-ahead, instant attack, exponential release. The gain never lets a frame exceed the
 * ceiling, so there are no clipped samples; the price is some audible distortion on strong overs, which is still
 * better than hard clipping. It is NOT a replacement for the native limiter and is never used when that one runs.
 */
public final class SafetyLimiter {
    public static final double DEFAULT_CEILING = 0.98;
    public static final double DEFAULT_RELEASE_MS = 80.0;

    private final double ceiling;
    private final double releaseCoef;
    private double gain = 1.0;

    public SafetyLimiter(double ceiling, double releaseMs, int sampleRate) {
        if (!(ceiling > 0.0 && ceiling <= 1.0)) throw new IllegalArgumentException("ceiling");
        if (sampleRate <= 0) throw new IllegalArgumentException("sampleRate");
        this.ceiling = ceiling;
        double samples = Math.max(1.0, releaseMs * 0.001 * sampleRate);
        this.releaseCoef = 1.0 - Math.exp(-1.0 / samples);
    }

    public SafetyLimiter(int sampleRate) {
        this(DEFAULT_CEILING, DEFAULT_RELEASE_MS, sampleRate);
    }

    /** Scales {@code frame[0..channels)} in place so no value exceeds the ceiling. Non-finite input becomes 0. */
    public void processFrame(double[] frame, int channels) {
        double peak = 0.0;
        for (int c = 0; c < channels; c++) {
            double v = frame[c];
            if (Double.isNaN(v) || Double.isInfinite(v)) {
                frame[c] = 0.0;
                continue;
            }
            double a = Math.abs(v);
            if (a > peak) peak = a;
        }
        double relaxed = gain + (1.0 - gain) * releaseCoef;
        if (peak * relaxed > ceiling) {
            gain = ceiling / peak;
        } else {
            gain = relaxed;
        }
        if (gain < 1.0) {
            for (int c = 0; c < channels; c++) frame[c] *= gain;
        }
    }

    public double gain() {
        return gain;
    }

    public void reset() {
        gain = 1.0;
    }
}
