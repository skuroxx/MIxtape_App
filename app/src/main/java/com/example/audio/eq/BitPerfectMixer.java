package com.example.audio.eq;

/**
 * Picks which USB-DAC mixer configuration to request for bit-perfect output, and says honestly what is known.
 *
 * Android 14+ lets an app ask for a BIT_PERFECT mixer on a USB device ({@code AudioMixerAttributes}). Each supported
 * entry has its own sample rate and encoding. Asking for one that does not match the stream that is playing gives no
 * bit-perfect guarantee, so the entry that matches the current stream is preferred. Pure Java: the caller passes plain
 * arrays read from the platform objects.
 */
public final class BitPerfectMixer {
    private BitPerfectMixer() {}

    /** Result of {@link #pick}: which entry, and whether it matches the stream format. */
    public static final class Pick {
        public final int index;
        public final boolean formatMatchesStream;

        Pick(int index, boolean formatMatchesStream) {
            this.index = index;
            this.formatMatchesStream = formatMatchesStream;
        }
    }

    /**
     * @param isBitPerfect per entry: true when its mixer behavior is BIT_PERFECT
     * @param sampleRates  per entry, Hz (0 = unknown)
     * @param encodings    per entry, Android / Media3 encoding constants (0 = unknown)
     * @param streamRate   sample rate of the stream that is playing, 0 if unknown
     * @param streamEncoding encoding of that stream, 0 if unknown
     * @return the best bit-perfect entry, or null when none of the entries is bit-perfect
     */
    public static Pick pick(boolean[] isBitPerfect, int[] sampleRates, int[] encodings, int streamRate, int streamEncoding) {
        int best = -1;
        int bestScore = Integer.MIN_VALUE;
        for (int i = 0; i < isBitPerfect.length; i++) {
            if (!isBitPerfect[i]) continue;
            int score = 0;
            boolean rateOk = streamRate > 0 && sampleRates[i] == streamRate;
            boolean encOk = streamEncoding != 0 && encodings[i] == streamEncoding;
            if (rateOk) score += 1000;
            if (encOk) score += 100;
            // no exact match: prefer the deeper encoding, then the higher rate (least lossy container for the stream)
            score += depthRank(encodings[i]) * 10;
            score += Math.min(sampleRates[i] / 1000, 9);
            if (score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        if (best < 0) return null;
        boolean match = streamRate > 0 && sampleRates[best] == streamRate
                && (streamEncoding == 0 || encodings[best] == streamEncoding);
        return new Pick(best, match);
    }

    private static int depthRank(int encoding) {
        switch (encoding) {
            case PcmFallback.ENCODING_PCM_32BIT:
            case PcmFallback.ENCODING_PCM_FLOAT: return 3;
            case PcmFallback.ENCODING_PCM_24BIT: return 2;
            case PcmFallback.ENCODING_PCM_16BIT: return 1;
            default: return 0;
        }
    }
}
