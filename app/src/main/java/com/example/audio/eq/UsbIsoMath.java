package com.example.audio.eq;

/** Isochronous packet sizing for the direct USB output: will one packet of this stream fit the DAC's endpoint? */
public final class UsbIsoMath {
    private UsbIsoMath() {}

    /** wMaxPacketSize carries extra transactions per microframe in bits 11-12. */
    public static int isoPacketBytes(int maxPacketSize) {
        return (maxPacketSize & 0x7FF) * (1 + ((maxPacketSize >> 11) & 3));
    }

    /** Worst-case bytes one packet must carry: one packet period of stereo frames, plus one frame for async drift. */
    public static int requiredPacketBytes(int rate, int wireBits, int interval, String speed) {
        boolean high = "high".equals(speed) || "super".equals(speed) || "super+".equals(speed);
        long periodUs = high ? 125L << Math.max(0, Math.min(15, interval - 1)) : 1000L;
        long frames = (rate * periodUs + 999_999L) / 1_000_000L;
        return (int) ((frames + 1) * 2 * (wireBits / 8));
    }
}
