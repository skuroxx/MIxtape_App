package com.example.audio.eq;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Pure-Java PCM converter used ONLY when the native DSP call fails in the middle of a stream (never expected).
 *
 * The old fallback copied the bytes unchanged whenever the input and output samples had the same size. That is wrong
 * for 32-bit integer <-> 32-bit float (same size, different meaning): the audio was handed on as noise. This version
 * decodes every supported encoding to float and encodes to the requested one, so a failed native call degrades to
 * "unprocessed but correct" instead of "loud garbage".
 *
 * Encoding values are the Android / Media3 constants (see {@link OutputFormatStatus}).
 */
public final class PcmFallback {
    private PcmFallback() {}

    public static final int ENCODING_PCM_16BIT = 2;
    public static final int ENCODING_PCM_FLOAT = 4;
    public static final int ENCODING_PCM_24BIT = 21;
    public static final int ENCODING_PCM_32BIT = 22;

    /** Bytes per sample, or 0 for an encoding this class does not handle. */
    public static int bytesPerSample(int encoding) {
        switch (encoding) {
            case ENCODING_PCM_16BIT: return 2;
            case ENCODING_PCM_24BIT: return 3;
            case ENCODING_PCM_32BIT:
            case ENCODING_PCM_FLOAT: return 4;
            default: return 0;
        }
    }

    /**
     * Converts {@code byteCount} bytes starting at {@code src}'s current position (little-endian, whole samples only)
     * into {@code out} at its current position. {@code src}'s position is left after the consumed bytes.
     *
     * @return bytes written, or -1 if an encoding is unsupported or {@code out} has too little room (nothing consumed)
     */
    public static int convert(ByteBuffer src, int byteCount, int inEncoding, ByteBuffer out, int outEncoding) {
        int inBytes = bytesPerSample(inEncoding);
        int outBytes = bytesPerSample(outEncoding);
        if (inBytes == 0 || outBytes == 0 || byteCount < 0 || src.remaining() < byteCount) return -1;
        int samples = byteCount / inBytes;
        if (out.remaining() < samples * outBytes) return -1;

        ByteBuffer s = src.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer o = out.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        if (inEncoding == outEncoding) {
            for (int i = 0; i < samples * inBytes; i++) o.put(s.get());
        } else {
            for (int i = 0; i < samples; i++) write(o, outEncoding, read(s, inEncoding));
        }
        src.position(src.position() + samples * inBytes);
        out.position(out.position() + samples * outBytes);
        return samples * outBytes;
    }

    private static float read(ByteBuffer b, int encoding) {
        switch (encoding) {
            case ENCODING_PCM_16BIT: return b.getShort() / 32768f;
            case ENCODING_PCM_24BIT: {
                int lo = b.get() & 0xFF;
                int mid = b.get() & 0xFF;
                int hi = b.get(); // sign-carrying byte
                return ((hi << 16) | (mid << 8) | lo) / 8388608f;
            }
            case ENCODING_PCM_32BIT: return (float) (b.getInt() / 2147483648.0);
            default: return b.getFloat();
        }
    }

    private static void write(ByteBuffer b, int encoding, float value) {
        double v = Float.isNaN(value) ? 0.0 : value;
        switch (encoding) {
            case ENCODING_PCM_16BIT:
                b.putShort((short) clamp(Math.round(v * 32768.0), -32768L, 32767L));
                break;
            case ENCODING_PCM_24BIT: {
                int s = (int) clamp(Math.round(v * 8388608.0), -8388608L, 8388607L);
                b.put((byte) (s & 0xFF));
                b.put((byte) ((s >> 8) & 0xFF));
                b.put((byte) ((s >> 16) & 0xFF));
                break;
            }
            case ENCODING_PCM_32BIT:
                b.putInt((int) clamp(Math.round(v * 2147483648.0), -2147483648L, 2147483647L));
                break;
            default:
                b.putFloat((float) v);
        }
    }

    private static long clamp(long v, long lo, long hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
