package com.example.audio.eq;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PcmGainTest {
    @Test public void unityGainLeavesBytesUntouched() {
        byte[] in = {1, 2, 3, 4, (byte) 0xFF, (byte) 0x7F};
        byte[] copy = in.clone();
        PcmGain.apply(in, in.length, PcmGain.ENC_16, 1f);
        assertArrayEquals(copy, in);
    }

    @Test public void halvesNegativeAndPositive16Bit() {
        // +1000 and -1000 as little-endian 16-bit
        byte[] b = {(byte) 0xE8, 0x03, 0x18, (byte) 0xFC};
        PcmGain.apply(b, b.length, PcmGain.ENC_16, 0.5f);
        assertArrayEquals(new byte[] {(byte) 0xF4, 0x01, (byte) 0x0C, (byte) 0xFE}, b); // +500, -500
    }

    @Test public void signExtends24Bit() {
        // -8388608 (full-scale negative) halved = -4194304
        byte[] b = {0x00, 0x00, (byte) 0x80};
        PcmGain.apply(b, b.length, PcmGain.ENC_24, 0.5f);
        assertArrayEquals(new byte[] {0x00, 0x00, (byte) 0xC0}, b);
    }

    @Test public void scales32BitWithoutOverflow() {
        // Integer.MAX_VALUE * 0.5
        byte[] b = {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x7F};
        PcmGain.apply(b, b.length, PcmGain.ENC_32, 0.5f);
        assertArrayEquals(new byte[] {0x00, 0x00, 0x00, 0x40}, b);
    }

    @Test public void ignoresTrailingPartialSample() {
        byte[] b = {0x10, 0x00, 0x7F};
        PcmGain.apply(b, b.length, PcmGain.ENC_16, 0.5f);
        assertEquals(0x08, b[0]);
        assertEquals(0x7F, b[2]);
    }

    @Test public void volumeMappingIsLinearAmplitudeNotSquared() {
        assertEquals(0f, PcmGain.fromVolumeIndex(0, 15), 0f);
        assertEquals(1f, PcmGain.fromVolumeIndex(15, 15), 0f);
        assertEquals(0.5f, PcmGain.fromVolumeIndex(5, 10), 1e-6f);
        assertEquals(1f, PcmGain.fromVolumeIndex(3, 0), 0f);
        // 50% = -6.02 dB (the squared curve gave -12.04 dB), 25% = -12.04 dB (squared: -24.08 dB)
        assertEquals(-6.02f, PcmGain.toDb(PcmGain.fromVolumeIndex(50, 100)), 0.01f);
        assertEquals(-12.04f, PcmGain.toDb(PcmGain.fromVolumeIndex(25, 100)), 0.01f);
    }

    @Test public void indexIsClampedToTheValidRange() {
        assertEquals(0f, PcmGain.fromVolumeIndex(-3, 15), 0f);
        assertEquals(1f, PcmGain.fromVolumeIndex(99, 15), 0f);
    }

    @Test public void topStepIsExactlyUnityAndLeavesBytesUntouched() {
        float g = PcmGain.effective(PcmGain.fromVolumeIndex(15, 15), 1f);
        assertEquals(1f, g, 0f);
        byte[] b = {1, 2, 3, 4};
        byte[] copy = b.clone();
        PcmGain.apply(b, b.length, PcmGain.ENC_16, g);
        assertArrayEquals(copy, b);
    }

    @Test public void fixedVolumeAppliesOnlyThePlayerVolume() {
        // fixed-volume mode passes systemGain = 1: the system step must not be applied at all
        assertEquals(0.5f, PcmGain.effective(1f, 0.5f), 0f);
    }

    @Test public void systemVolumeIsAppliedExactlyOnce() {
        float system = PcmGain.fromVolumeIndex(10, 20); // 0.5
        assertEquals(0.25f, PcmGain.effective(system, 0.5f), 1e-6f);
    }

    @Test public void effectiveGainStaysInsideSafeLimits() {
        assertEquals(1f, PcmGain.effective(3f, 5f), 0f);          // never a boost
        assertEquals(0f, PcmGain.effective(-1f, 1f), 0f);
        assertEquals(0f, PcmGain.effective(Float.NaN, 1f), 0f);   // NaN is silence, not full scale
        assertEquals(0f, PcmGain.effective(1f, Float.NaN), 0f);
        assertEquals(0f, PcmGain.effective(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY), 0f);
    }

    @Test public void rampMovesFromOldToNewGainAcrossTheBuffer() {
        short[] full = new short[100];
        byte[] b = new byte[200];
        for (int i = 0; i < 100; i++) { b[i * 2] = (byte) 0xE8; b[i * 2 + 1] = 0x03; full[i] = 1000; } // +1000
        PcmGain.apply(b, b.length, PcmGain.ENC_16, 1f, 0.5f);
        int first = (short) ((b[0] & 0xFF) | (b[1] << 8));
        int last = (short) ((b[198] & 0xFF) | (b[199] << 8));
        assertEquals(995, first, 6);   // just below full scale gain
        assertEquals(500, last, 1);    // lands on the new gain
        int prev = 2000;
        for (int i = 0; i < 100; i++) {
            int v = (short) ((b[i * 2] & 0xFF) | (b[i * 2 + 1] << 8));
            org.junit.Assert.assertTrue("monotonic ramp, no step", v <= prev);
            prev = v;
        }
    }

    @Test public void equalRampEndsTakeTheExactPath() {
        byte[] b = {(byte) 0xE8, 0x03, 0x18, (byte) 0xFC};
        PcmGain.apply(b, b.length, PcmGain.ENC_16, 0.5f, 0.5f);
        assertArrayEquals(new byte[] {(byte) 0xF4, 0x01, (byte) 0x0C, (byte) 0xFE}, b);
    }

    @Test public void floatRampAndUnity() {
        float[] a = {1f, 1f, 1f, 1f};
        PcmGain.applyFloat(a, 4, 1f, 0f);
        assertEquals(0f, a[3], 1e-6f);
        assertEquals(0.75f, a[0], 1e-6f);
        float[] u = {0.3f, -0.4f};
        PcmGain.applyFloat(u, 2, 1f, 1f);
        assertEquals(0.3f, u[0], 0f);
    }
}
