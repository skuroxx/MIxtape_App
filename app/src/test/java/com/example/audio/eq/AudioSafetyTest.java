package com.example.audio.eq;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.Test;

/** Fallback safety, bit-perfect selection and status wording. Pure Java, no Android classes. */
public class AudioSafetyTest {

    private static ByteBuffer buf(int bytes) {
        return ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    // ------------------------------------------------------------------ PcmFallback

    @Test
    public void int32ToFloatIsConvertedNotCopied() {
        // the old fallback copied same-size samples byte for byte: 0x40000000 read as a float is ~2.0, not 0.5
        ByteBuffer src = buf(4);
        src.putInt(0x40000000).flip();
        ByteBuffer out = buf(4);
        assertEquals(4, PcmFallback.convert(src, 4, PcmFallback.ENCODING_PCM_32BIT, out, PcmFallback.ENCODING_PCM_FLOAT));
        out.flip();
        assertEquals(0.5f, out.getFloat(), 1e-7f);
    }

    @Test
    public void floatToInt32IsConvertedNotCopied() {
        ByteBuffer src = buf(4);
        src.putFloat(0.5f).flip();
        ByteBuffer out = buf(4);
        PcmFallback.convert(src, 4, PcmFallback.ENCODING_PCM_FLOAT, out, PcmFallback.ENCODING_PCM_32BIT);
        out.flip();
        assertEquals(0x40000000, out.getInt());
    }

    @Test
    public void sixteenAndTwentyFourBitSurviveTheFloatRoundTripExactly() {
        int[] encs = {PcmFallback.ENCODING_PCM_16BIT, PcmFallback.ENCODING_PCM_24BIT};
        for (int enc : encs) {
            int bps = PcmFallback.bytesPerSample(enc);
            int n = 4001;
            ByteBuffer original = buf(n * bps);
            for (int i = 0; i < n; i++) {
                int v = enc == PcmFallback.ENCODING_PCM_16BIT ? -32768 + (i * 16) : -8388608 + (i * 4192);
                if (enc == PcmFallback.ENCODING_PCM_16BIT) original.putShort((short) v);
                else { original.put((byte) v); original.put((byte) (v >> 8)); original.put((byte) (v >> 16)); }
            }
            original.flip();
            ByteBuffer asFloat = buf(n * 4);
            PcmFallback.convert(original.duplicate().order(ByteOrder.LITTLE_ENDIAN), n * bps, enc, asFloat, PcmFallback.ENCODING_PCM_FLOAT);
            asFloat.flip();
            ByteBuffer back = buf(n * bps);
            PcmFallback.convert(asFloat, n * 4, PcmFallback.ENCODING_PCM_FLOAT, back, enc);
            back.flip();
            for (int i = 0; i < n * bps; i++) assertEquals("enc " + enc + " byte " + i, original.get(i), back.get(i));
        }
    }

    @Test
    public void overshootClampsAndNanBecomesSilence() {
        ByteBuffer src = buf(12);
        src.putFloat(3.0f).putFloat(-3.0f).putFloat(Float.NaN).flip();
        ByteBuffer out = buf(6);
        PcmFallback.convert(src, 12, PcmFallback.ENCODING_PCM_FLOAT, out, PcmFallback.ENCODING_PCM_16BIT);
        out.flip();
        assertEquals(32767, out.getShort());
        assertEquals(-32768, out.getShort());
        assertEquals(0, out.getShort());
    }

    @Test
    public void badArgumentsConsumeNothing() {
        ByteBuffer src = buf(8);
        src.putFloat(1f).putFloat(1f).flip();
        ByteBuffer small = buf(2);
        assertEquals(-1, PcmFallback.convert(src, 8, PcmFallback.ENCODING_PCM_FLOAT, small, PcmFallback.ENCODING_PCM_16BIT));
        assertEquals(0, src.position());
        assertEquals(-1, PcmFallback.convert(src, 8, 12345, buf(16), PcmFallback.ENCODING_PCM_16BIT));
        assertEquals(0, src.position());
    }

    @Test
    public void partialFrameBytesAreLeftAlone() {
        ByteBuffer src = buf(7);
        for (int i = 0; i < 7; i++) src.put((byte) 1);
        src.flip();
        ByteBuffer out = buf(12);
        assertEquals(12, PcmFallback.convert(src, 7, PcmFallback.ENCODING_PCM_16BIT, out, PcmFallback.ENCODING_PCM_FLOAT));
        assertEquals(6, src.position()); // 3 whole samples consumed, the odd byte is not
    }

    // ------------------------------------------------------------------ SafetyLimiter

    @Test
    public void limiterNeverLetsAFrameExceedTheCeiling() {
        SafetyLimiter lim = new SafetyLimiter(48000);
        double[] f = new double[2];
        double worst = 0;
        for (int i = 0; i < 48000; i++) {
            double x = 4.0 * Math.sin(2 * Math.PI * 440.0 * i / 48000.0);
            f[0] = x;
            f[1] = -0.7 * x;
            lim.processFrame(f, 2);
            worst = Math.max(worst, Math.max(Math.abs(f[0]), Math.abs(f[1])));
        }
        assertTrue("peak " + worst, worst <= SafetyLimiter.DEFAULT_CEILING + 1e-12);
    }

    @Test
    public void limiterIsTransparentBelowTheCeilingAndRecoversAfterABurst() {
        SafetyLimiter lim = new SafetyLimiter(48000);
        double[] f = {0.5, -0.5};
        for (int i = 0; i < 1000; i++) {
            f[0] = 0.5; f[1] = -0.5;
            lim.processFrame(f, 2);
            assertEquals(0.5, f[0], 0.0);
        }
        f[0] = 3.0; f[1] = 3.0;
        lim.processFrame(f, 2);
        assertTrue(lim.gain() < 0.4);
        for (int i = 0; i < 48000; i++) { f[0] = 0.1; f[1] = 0.1; lim.processFrame(f, 2); }
        assertTrue("gain " + lim.gain(), lim.gain() > 0.999);
    }

    @Test
    public void limiterTurnsNonFiniteInputIntoSilence() {
        SafetyLimiter lim = new SafetyLimiter(44100);
        double[] f = {Double.NaN, Double.POSITIVE_INFINITY};
        lim.processFrame(f, 2);
        assertEquals(0.0, f[0], 0.0);
        assertEquals(0.0, f[1], 0.0);
    }

    // ------------------------------------------------------------------ FallbackGain

    @Test
    public void fallbackGainCapsPositiveGainOnly() {
        assertEquals(6f, FallbackGain.capDb(12f), 0f);
        assertEquals(3f, FallbackGain.capDb(3f), 0f);
        assertEquals(-8f, FallbackGain.capDb(-8f), 0f);
        assertEquals(0f, FallbackGain.capDb(Float.NaN), 0f);
        assertTrue(FallbackGain.wasCapped(12f));
        assertFalse(FallbackGain.wasCapped(6f));
    }

    // ------------------------------------------------------------------ BitPerfectMixer / Status

    private static final int E16 = PcmFallback.ENCODING_PCM_16BIT;
    private static final int E24 = PcmFallback.ENCODING_PCM_24BIT;
    private static final int E32 = PcmFallback.ENCODING_PCM_32BIT;

    @Test
    public void bitPerfectPickPrefersTheEntryThatMatchesTheStream() {
        boolean[] bp = {true, true, true, false};
        int[] rate = {44100, 48000, 96000, 48000};
        int[] enc = {E16, E16, E24, E16};
        BitPerfectMixer.Pick p = BitPerfectMixer.pick(bp, rate, enc, 48000, E16);
        assertNotNull(p);
        assertEquals(1, p.index);
        assertTrue(p.formatMatchesStream);
    }

    @Test
    public void bitPerfectPickIgnoresNonBitPerfectEntriesEvenIfTheyMatch() {
        boolean[] bp = {false, true};
        int[] rate = {48000, 96000};
        int[] enc = {E16, E24};
        BitPerfectMixer.Pick p = BitPerfectMixer.pick(bp, rate, enc, 48000, E16);
        assertNotNull(p);
        assertEquals(1, p.index);
        assertFalse(p.formatMatchesStream); // honest: engaged-but-not-matching must not be reported as a match
    }

    @Test
    public void bitPerfectPickWithUnknownStreamTakesTheDeepestHighestEntry() {
        boolean[] bp = {true, true, true};
        int[] rate = {44100, 192000, 96000};
        int[] enc = {E16, E32, E24};
        BitPerfectMixer.Pick p = BitPerfectMixer.pick(bp, rate, enc, 0, 0);
        assertNotNull(p);
        assertEquals(1, p.index);
        assertFalse(p.formatMatchesStream);
    }

    @Test
    public void bitPerfectPickIsNullWithoutABitPerfectEntry() {
        assertNull(BitPerfectMixer.pick(new boolean[]{false, false}, new int[]{48000, 44100}, new int[]{E16, E16}, 48000, E16));
        assertNull(BitPerfectMixer.pick(new boolean[0], new int[0], new int[0], 48000, E16));
    }

    @Test
    public void bitPerfectStatusNeverClaimsMoreThanIsKnown() {
        assertEquals(BitPerfectStatus.NOT_REQUESTED, BitPerfectStatus.of(false, true, true, true, true, true));
        assertEquals(BitPerfectStatus.OS_TOO_OLD, BitPerfectStatus.of(true, false, true, true, true, true));
        assertEquals(BitPerfectStatus.NO_USB_DEVICE, BitPerfectStatus.of(true, true, false, true, true, true));
        assertEquals(BitPerfectStatus.DEVICE_HAS_NO_BIT_PERFECT_MIXER, BitPerfectStatus.of(true, true, true, false, true, true));
        assertEquals(BitPerfectStatus.REQUEST_REFUSED, BitPerfectStatus.of(true, true, true, true, false, true));
        assertEquals(BitPerfectStatus.ENGAGED_FORMAT_UNCONFIRMED, BitPerfectStatus.of(true, true, true, true, true, false));
        assertEquals(BitPerfectStatus.ENGAGED, BitPerfectStatus.of(true, true, true, true, true, true));
        assertFalse(BitPerfectStatus.NO_USB_DEVICE.isEngaged());
        assertTrue(BitPerfectStatus.ENGAGED_FORMAT_UNCONFIRMED.isEngaged());
    }
}
