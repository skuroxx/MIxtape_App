package com.example.audio.eq;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UsbIsoMathTest {
    @Test public void extraTransactionsMultiplyPacketSize() {
        assertEquals(1024, UsbIsoMath.isoPacketBytes(1024));
        assertEquals(3072, UsbIsoMath.isoPacketBytes(1024 | (2 << 11)));
    }

    @Test public void fullSpeed44k1Stereo16() {
        // 1 ms packet = 45 frames (ceil 44.1) + 1 = 46 frames * 2 ch * 2 bytes
        assertEquals(184, UsbIsoMath.requiredPacketBytes(44100, 16, 1, "full"));
    }

    @Test public void highSpeed192k24FitsOneMicroframeOfAHighSpeedEndpoint() {
        // 125 us = 24 frames + 1 = 25 * 2 * 3
        assertEquals(150, UsbIsoMath.requiredPacketBytes(192000, 24, 1, "high"));
    }

    @Test public void fullSpeedCannotCarry192k24() {
        // 1 ms = 192 frames + 1 -> 1158 bytes; a full-speed endpoint holds at most 1023
        assertTrue(UsbIsoMath.requiredPacketBytes(192000, 24, 1, "full") > 1023);
    }

    @Test public void longerIntervalNeedsBiggerPackets() {
        assertEquals(2 * UsbIsoMath.requiredPacketBytes(48000, 16, 1, "high") - 4,
                UsbIsoMath.requiredPacketBytes(48000, 16, 2, "high"));
    }
}
