package com.example.audio.eq;

import java.util.Locale;

/** One honest line for the whole path, stream to DAC. "Bit-perfect" appears only when Android confirmed it and the formats match. */
public final class SignalPath {
    private SignalPath() {}

    public static String describe(int streamRate, int streamEncoding, boolean dspBypassed, BitPerfectStatus bp,
                                  int mixerRate, int mixerEncoding, String output) {
        String stream = streamRate > 0 ? format(streamRate, streamEncoding) : "no stream yet";
        String mixer;
        if (bp == BitPerfectStatus.ENGAGED) {
            mixer = "bit-perfect USB mixer " + format(mixerRate, mixerEncoding);
        } else if (bp == BitPerfectStatus.ENGAGED_FORMAT_UNCONFIRMED) {
            mixer = "USB mixer " + format(mixerRate, mixerEncoding) + " (stream differs, not verified bit-perfect)";
        } else {
            mixer = "Android system mixer";
        }
        return stream + " → " + (dspBypassed ? "DSP bypassed" : "DSP") + " → " + mixer + " → "
                + (output == null || output.isEmpty() ? "unknown output" : output);
    }

    /** The line while PCM goes straight to the DAC: Android's mixer is not in the path at all. */
    public static String direct(int streamRate, int streamEncoding, String dacDetail) {
        String stream = streamRate > 0 ? format(streamRate, streamEncoding) : "no stream yet";
        return stream + " → DSP bypassed → direct USB output (Android mixer bypassed) → "
                + (dacDetail == null || dacDetail.isEmpty() ? "USB DAC" : dacDetail);
    }

    private static String format(int rate, int encoding) {
        return String.format(Locale.US, "%.1f kHz %s", rate / 1000.0, OutputFormatStatus.encodingName(encoding));
    }
}
