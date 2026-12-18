package com.example.audio.eq;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

public class SignalPathTest {
    @Test public void engagedNamesTheMixer() {
        assertEquals("44.1 kHz 16-bit PCM → DSP bypassed → bit-perfect USB mixer 44.1 kHz 16-bit PCM → Dongle",
                SignalPath.describe(44100, 2, true, BitPerfectStatus.ENGAGED, 44100, 2, "Dongle"));
    }

    @Test public void mismatchIsNeverCalledBitPerfect() {
        String s = SignalPath.describe(44100, 2, true, BitPerfectStatus.ENGAGED_FORMAT_UNCONFIRMED, 48000, 21, "Dongle");
        assertFalse(s.contains("bit-perfect USB mixer"));
    }

    @Test public void directNamesTheBypassedMixer() {
        assertEquals("96.0 kHz 24-bit PCM → DSP bypassed → direct USB output (Android mixer bypassed) → Dongle · 96.0 kHz",
                SignalPath.direct(96000, 21, "Dongle · 96.0 kHz"));
    }

    @Test public void noUsbFallsBackToSystemMixer() {
        assertEquals("no stream yet → DSP → Android system mixer → unknown output",
                SignalPath.describe(0, 0, false, BitPerfectStatus.NO_USB_DEVICE, 0, 0, null));
    }
}
