package com.example.audio.eq;

/**
 * Software volume for the direct USB output, which bypasses Android's mixer and so its volume. Gain 1.0 leaves the bytes
 * untouched (bit-exact); anything lower is ordinary software scaling and is not bit-perfect.
 */
public final class PcmGain {
    private PcmGain() {}

    /** Media3 PCM encoding constants (C.ENCODING_PCM_16BIT / 24BIT / 32BIT). */
    public static final int ENC_16 = 2;
    public static final int ENC_24 = 0x15;
    public static final int ENC_32 = 0x16;

    /**
     * System media volume step to a linear gain for the direct USB path, which bypasses Android's mixer and so its volume.
     *
     * Mapping: linear in AMPLITUDE, gain = index / max. Every halving of the volume step is -6.02 dB (50% = -6 dB,
     * 25% = -12 dB), the top step is exactly 0 dB (bit-exact) and step 0 is silence.
     *
     * Why not the previous (index/max)^2: that is -12 dB at 50% and -24 dB at 25%, which is an unintended 40*log10
     * law nobody chose, and it made USB Direct far quieter than any other player on the same slider position.
     *
     * Why not Android's own curve: AudioFlinger's STREAM_MUSIC table is a piecewise curve in dB (very roughly -58 dB at
     * the bottom step, about -40 dB at 20%, about -17 dB at 60%, 0 dB at 100%; per-device-category tables differ). It
     * assumes the analog gain stage that follows, and it is steeper than both curves here, so copying it in software
     * would give the DAC less usable resolution and a quieter result than a linear law. The trade-off is that at the
     * same slider position this path can sound louder than Android's own USB route. That relationship is a tuning
     * decision and has NOT been measured against a physical DAC; use [fixedVolume][com.example.player.usb.UsbDirectConfig]
     * to leave the level entirely to the DAC. A software gain below 1 is ordinary PCM scaling and is not bit-perfect.
     */
    public static float fromVolumeIndex(int index, int max) {
        if (max <= 0) return 1f;
        return Math.max(0, Math.min(index, max)) / (float) max;
    }

    /**
     * The one gain the sink applies: system step gain times the player volume (which already carries ReplayGain,
     * preamp, master volume, crossfade, ducking and sleep fade), clamped to [0, 1]. A NaN becomes silence, never a boost.
     * Pass {@code systemGain = 1f} for fixed-volume mode so the system volume is not applied at all.
     */
    public static float effective(float systemGain, float playerVolume) {
        float s = Float.isNaN(systemGain) ? 0f : Math.max(0f, Math.min(1f, systemGain));
        float p = Float.isNaN(playerVolume) ? 0f : Math.max(0f, Math.min(1f, playerVolume));
        return s * p;
    }

    /** dB equivalent of a linear gain (-120 dB for silence), for diagnostics. */
    public static float toDb(float gain) {
        return gain <= 1e-6f ? -120f : (float) (20.0 * Math.log10(gain));
    }

    /** Scales interleaved little-endian integer PCM in place. Unknown encodings are left alone. */
    public static void apply(byte[] b, int len, int encoding, float gain) {
        if (gain >= 1f) return;
        if (encoding == ENC_16) {
            for (int i = 0; i + 1 < len; i += 2) {
                int s = (short) ((b[i] & 0xFF) | (b[i + 1] << 8));
                int v = Math.round(s * gain);
                b[i] = (byte) v;
                b[i + 1] = (byte) (v >> 8);
            }
        } else if (encoding == ENC_24) {
            for (int i = 0; i + 2 < len; i += 3) {
                int s = ((b[i] & 0xFF) | ((b[i + 1] & 0xFF) << 8) | (b[i + 2] << 16));
                int v = Math.round(s * gain);
                b[i] = (byte) v;
                b[i + 1] = (byte) (v >> 8);
                b[i + 2] = (byte) (v >> 16);
            }
        } else if (encoding == ENC_32) {
            for (int i = 0; i + 3 < len; i += 4) {
                int s = (b[i] & 0xFF) | ((b[i + 1] & 0xFF) << 8) | ((b[i + 2] & 0xFF) << 16) | (b[i + 3] << 24);
                long v = Math.round((double) s * gain);
                b[i] = (byte) v;
                b[i + 1] = (byte) (v >> 8);
                b[i + 2] = (byte) (v >> 16);
                b[i + 3] = (byte) (v >> 24);
            }
        }
    }

    /** Scales float PCM in place. */
    public static void applyFloat(float[] a, int n, float gain) {
        if (gain >= 1f) return;
        for (int i = 0; i < n; i++) a[i] *= gain;
    }

    /**
     * Like {@link #apply(byte[], int, int, float)} but moves linearly from {@code from} to {@code to} across the buffer,
     * so a gain change that arrives between two buffers (a volume key, a new track's ReplayGain) fades in over one buffer
     * instead of stepping. Equal gains take the exact fast path; unity on both ends leaves the bytes untouched.
     */
    public static void apply(byte[] b, int len, int encoding, float from, float to) {
        if (from == to) { apply(b, len, encoding, to); return; }
        if (encoding == ENC_16) {
            int n = len / 2;
            for (int k = 0; k < n; k++) {
                int i = k * 2;
                float g = from + (to - from) * (k + 1) / n;
                int s = (short) ((b[i] & 0xFF) | (b[i + 1] << 8));
                int v = Math.round(s * g);
                b[i] = (byte) v;
                b[i + 1] = (byte) (v >> 8);
            }
        } else if (encoding == ENC_24) {
            int n = len / 3;
            for (int k = 0; k < n; k++) {
                int i = k * 3;
                float g = from + (to - from) * (k + 1) / n;
                int s = ((b[i] & 0xFF) | ((b[i + 1] & 0xFF) << 8) | (b[i + 2] << 16));
                int v = Math.round(s * g);
                b[i] = (byte) v;
                b[i + 1] = (byte) (v >> 8);
                b[i + 2] = (byte) (v >> 16);
            }
        } else if (encoding == ENC_32) {
            int n = len / 4;
            for (int k = 0; k < n; k++) {
                int i = k * 4;
                float g = from + (to - from) * (k + 1) / n;
                int s = (b[i] & 0xFF) | ((b[i + 1] & 0xFF) << 8) | ((b[i + 2] & 0xFF) << 16) | (b[i + 3] << 24);
                long v = Math.round((double) s * g);
                b[i] = (byte) v;
                b[i + 1] = (byte) (v >> 8);
                b[i + 2] = (byte) (v >> 16);
                b[i + 3] = (byte) (v >> 24);
            }
        }
    }

    /** Float PCM ramp, see {@link #apply(byte[], int, int, float, float)}. */
    public static void applyFloat(float[] a, int n, float from, float to) {
        if (from == to) { applyFloat(a, n, to); return; }
        for (int i = 0; i < n; i++) a[i] *= from + (to - from) * (i + 1) / n;
    }
}
