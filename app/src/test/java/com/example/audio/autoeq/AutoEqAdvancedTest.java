package com.example.audio.autoeq;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class AutoEqAdvancedTest {

    private static final String HD600 =
            "Preamp: -6.3 dB\nFilter 1: ON LSC Fc 105 Hz Gain 6.3 dB Q 0.70\nFilter 2: ON PK Fc 10000 Hz Gain 4.4 dB Q 0.75\n"
                    + "Filter 3: ON PK Fc 157 Hz Gain -2.1 dB Q 0.77\nFilter 4: ON PK Fc 1298 Hz Gain -1.8 dB Q 1.90\n"
                    + "Filter 5: ON PK Fc 3326 Hz Gain -2.1 dB Q 3.51\nFilter 6: ON HSC Fc 10000 Hz Gain -3.5 dB Q 0.70\n"
                    + "Filter 7: ON PK Fc 4394 Hz Gain 1.4 dB Q 6.00\nFilter 8: ON PK Fc 57 Hz Gain 0.7 dB Q 4.58\n"
                    + "Filter 9: ON PK Fc 5637 Hz Gain -1.7 dB Q 5.98\nFilter 10: ON PK Fc 6413 Hz Gain 1.7 dB Q 5.98\n";

    private static AutoEqProfile hd600() {
        return AutoEqParser.parse(HD600, "HD 600").getProfile();
    }

    // ------------------------------------------------------------------ strength

    @Test
    public void fullStrengthIsTheOriginalAndOutOfRangeIsClamped() {
        AutoEqProfile p = hd600();
        assertTrue(p == p.withStrength(1f, 48000));
        assertTrue(p == p.withStrength(7f, 48000));
        assertTrue(p == p.withStrength(Float.NaN, 48000));
        AutoEqProfile zero = p.withStrength(-3f, 48000);
        for (AutoEqFilter f : zero.filters()) assertEquals(0.0, f.gainDb, 0);
    }

    @Test
    public void zeroStrengthChangesNothingAndNeedsNoPreamp() {
        AutoEqProfile z = hd600().withStrength(0f, 48000);
        assertEquals(0.0, z.preampDb, 0);
        assertEquals(10, z.filters().size());
        // flat response at every frequency
        double[] g = EffectiveEq.logGrid(100, 20, 20000);
        for (double hz : g) assertEquals(0.0, AutoEqProfile.cascadeGainDb(z.filters(), hz, 48000), 1e-9);
    }

    @Test
    public void strengthScalesGainsOnlyNeverFrequencyQOrType() {
        AutoEqProfile p = hd600(), h = p.withStrength(0.5f, 48000);
        for (int i = 0; i < 10; i++) {
            AutoEqFilter a = p.filters().get(i), b = h.filters().get(i);
            assertEquals(a.type, b.type);
            assertEquals(a.freqHz, b.freqHz, 0);
            assertEquals(a.q, b.q, 0);
            assertEquals(a.gainDb * 0.5, b.gainDb, 1e-6);
        }
    }

    @Test
    public void scaledProfileCannotClipAndStaysCloseToProportional() {
        AutoEqProfile p = hd600();
        double[] g = EffectiveEq.logGrid(200, 20, 20000);
        float prevPeak = -1;
        double worstDev = 0;
        for (float s = 0.1f; s <= 1.0001f; s += 0.1f) {
            AutoEqProfile h = p.withStrength(s, 48000);
            // the loudest point after the preamp never exceeds 0 dB (the author's own margin shrinks with s)
            float peakAfterPreamp = AutoEqProfile.peakGainDb(h.filters(), 48000) + h.preampDb;
            assertTrue("s=" + s + " peak after preamp " + peakAfterPreamp, peakAfterPreamp <= 0.001f);
            float peak = AutoEqProfile.peakGainDb(h.filters(), 48000);
            assertTrue(peak >= prevPeak - 1e-4); // more strength = more correction, monotonically
            prevPeak = peak;
            for (double hz : g) {
                double full = AutoEqProfile.cascadeGainDb(p.filters(), hz, 48000);
                double part = AutoEqProfile.cascadeGainDb(h.filters(), hz, 48000);
                worstDev = Math.max(worstDev, Math.abs(part - s * full));
            }
        }
        System.out.println("  strength: worst deviation from exactly s x full response = " + worstDev + " dB");
        assertTrue("deviation " + worstDev, worstDev < 0.5);
        // the preamp at 50% is NOT simply half the preamp: it follows the scaled curve
        AutoEqProfile half = p.withStrength(0.5f, 48000);
        assertEquals(-3.15, half.preampDb, 0.25);
    }

    @Test
    public void cutOnlyProfileKeepsItsMargin() {
        AutoEqProfile cut = AutoEqParser.parse("Preamp: 0 dB\nFilter 1: ON PK Fc 3000 Hz Gain -6 dB Q 2\n", "c").getProfile();
        AutoEqProfile h = cut.withStrength(0.5f, 48000);
        assertEquals(-3.0, h.filters().get(0).gainDb, 1e-6);
        assertTrue(h.preampDb <= 0.001f && h.preampDb > -0.2f);
    }

    // ------------------------------------------------------------------ effective EQ

    private static final float[] ISO = {31.5f, 63f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f};
    private static final float[] BASS = {6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f};

    @Test
    public void effectiveEqOrdersAndSumsGain() {
        AutoEqProfile custom = AutoEqParser.parse("Preamp: -2 dB\nFilter 1: ON PK Fc 1000 Hz Gain 3 dB Q 1\n", "c").getProfile();
        EffectiveEq e = EffectiveEq.build(hd600(), 1f, custom, ISO, BASS, true, 1.5f, -0.5f, false, 48000);
        assertEquals(10 + 1 + 10, e.filters.size());
        assertEquals(AutoEqFilter.Type.LOW_SHELF, e.filters.get(0).type);      // AutoEq first
        assertEquals(1000.0, e.filters.get(10).freqHz, 0);                      // then custom
        assertEquals(31.5, e.filters.get(11).freqHz, 0);                        // then the preset's octave bands
        assertEquals(1.5 - 0.5 - 6.3 - 2.0, e.gainDb, 1e-5);
        assertTrue(e.eqActive);
        assertFalse(e.bypass);
    }

    @Test
    public void effectiveEqRespectsEachSwitchAndDirect() {
        EffectiveEq none = EffectiveEq.build(null, 1f, null, ISO, BASS, false, 0f, 0f, false, 48000);
        assertTrue(none.filters.isEmpty());
        assertFalse(none.eqActive);
        EffectiveEq direct = EffectiveEq.build(hd600(), 1f, null, ISO, BASS, true, 3f, 0f, true, 48000);
        assertTrue(direct.bypass);
        assertTrue(direct.filters.isEmpty());
        assertEquals(0.0, direct.gainDb, 0);
        assertEquals(0.0, direct.responseDb(new double[]{100, 1000}, 48000)[0], 0);
        // strength reaches the engine list
        EffectiveEq weak = EffectiveEq.build(hd600(), 0.25f, null, null, null, false, 0f, 0f, false, 48000);
        assertEquals(6.3 * 0.25, weak.filters.get(0).gainDb, 1e-5);
    }

    @Test
    public void effectiveEqNeverExceedsTheEngineCapacity() {
        StringBuilder sb = new StringBuilder("Preamp: -1 dB\n");
        for (int i = 0; i < 16; i++) sb.append("Filter ").append(i + 1).append(": ON PK Fc ").append(200 + i * 100).append(" Hz Gain 1 dB Q 1\n");
        AutoEqProfile big = AutoEqParser.parse(sb.toString(), "b").getProfile();
        EffectiveEq e = EffectiveEq.build(big, 1f, big, ISO, BASS, true, 0f, 0f, false, 48000);
        assertEquals(16 + 16 + 10, e.filters.size());
        assertTrue(e.filters.size() <= EffectiveEq.MAX_BANDS);
    }

    @Test
    public void graphResponseMatchesTheAppliedFilters() {
        EffectiveEq e = EffectiveEq.build(hd600(), 0.6f, null, ISO, BASS, true, 0f, 0f, false, 48000);
        double[] g = EffectiveEq.logGrid(50, 20, 20000);
        double[] r = e.responseDb(g, 48000);
        for (int i = 0; i < g.length; i++) {
            assertEquals(AutoEqProfile.cascadeGainDb(e.filters, g[i], 48000), r[i], 0);
        }
        assertEquals(20.0, g[0], 1e-9);
        assertEquals(20000.0, g[49], 1e-6);
    }

    // ------------------------------------------------------------------ CSV

    // Real rows from AutoEq's live "AKG K701.csv" (oratory1990): header + 20.00-22.76 Hz and 104-106 Hz, then
    // generated rows (clearly above 106 Hz) so the file reaches the parser's minimum length.
    private static String csv(String header, boolean newOrder) {
        String[][] real = {
                {"20.00", "-2.15", "-2.15", "-7.88", "-7.88", "6.00", "6.10", "2.38", "3.85", "3.85", "5.74"},
                {"20.20", "-2.11", "-2.11", "-7.87", "-7.87", "6.00", "6.09", "2.45", "3.89", "3.89", "5.77"},
                {"20.40", "-2.07", "-2.06", "-7.86", "-7.86", "6.00", "6.07", "2.52", "3.93", "3.94", "5.80"},
                {"20.61", "-2.01", "-2.01", "-7.82", "-7.83", "6.00", "6.06", "2.60", "3.99", "3.99", "5.82"},
                {"20.81", "-1.95", "-1.95", "-7.79", "-7.80", "6.00", "6.05", "2.67", "4.05", "4.05", "5.85"},
                {"21.02", "-1.89", "-1.88", "-7.76", "-7.75", "6.00", "6.04", "2.75", "4.11", "4.12", "5.87"},
                {"21.23", "-1.82", "-1.82", "-7.70", "-7.71", "6.00", "6.03", "2.83", "4.18", "4.18", "5.88"},
                {"21.44", "-1.76", "-1.75", "-7.65", "-7.65", "6.00", "6.02", "2.91", "4.24", "4.25", "5.89"},
                {"21.66", "-1.69", "-1.69", "-7.59", "-7.59", "6.00", "6.01", "3.00", "4.31", "4.31", "5.90"},
                {"21.87", "-1.63", "-1.63", "-7.53", "-7.54", "6.00", "6.00", "3.08", "4.37", "4.37", "5.90"},
                {"22.09", "-1.58", "-1.57", "-7.49", "-7.48", "6.00", "5.99", "3.17", "4.42", "4.43", "5.91"},
                {"22.31", "-1.50", "-1.50", "-7.41", "-7.41", "6.00", "5.99", "3.27", "4.50", "4.50", "5.91"},
                {"22.54", "-1.44", "-1.43", "-7.35", "-7.35", "6.00", "5.98", "3.36", "4.56", "4.57", "5.91"},
                {"22.76", "-1.37", "-1.37", "-7.28", "-7.27", "6.00", "5.98", "3.46", "4.63", "4.63", "5.91"},
                {"104.32", "2.18", "2.19", "-0.54", "-0.54", "0.53", "0.47", "-0.11", "2.72", "2.72", "2.73"},
                {"105.37", "2.15", "2.15", "-0.53", "-0.53", "0.52", "0.46", "-0.16", "2.68", "2.67", "2.68"},
                {"106.42", "2.12", "2.12", "-0.51", "-0.51", "0.51", "0.44", "-0.20", "2.63", "2.62", "2.63"}};
        StringBuilder sb = new StringBuilder(header).append("\r\n");
        List<String[]> rows = new java.util.ArrayList<>(java.util.Arrays.asList(real));
        for (int i = 0; i < 10; i++) rows.add(new String[]{String.valueOf(200 + i * 100), "1.0", "1.0", "0", "0", "0", "0", "0", "1.0", "1.0", "2.0"});
        for (String[] r : rows) {
            // header order in the live files: frequency,raw,smoothed,error,...,target; older docs: frequency,raw,error,smoothed,...
            sb.append(String.join(",", r)).append("\r\n");
        }
        return sb.toString();
    }

    @Test
    public void csvParsesByHeaderName() {
        String live = "frequency,raw,smoothed,error,error_smoothed,equalization,parametric_eq,fixed_band_eq,equalized_raw,equalized_smoothed,target";
        AutoEqCsv.Measurement m = AutoEqCsv.parse(csv(live, true));
        assertNotNull(m);
        assertEquals(27, m.freqHz.length);
        assertEquals(20.0, m.freqHz[0], 0);
        assertEquals(-2.15, m.rawDb[0], 1e-9);
        assertEquals(5.74, m.targetDb[0], 1e-9);
        assertEquals(106.42, m.freqHz[16], 0);
        assertTrue(m.hasTarget());
        // a file with the older column order finds the same columns by name
        String older = "frequency,raw,error,smoothed,error_smoothed,equalization,parametric_eq,fixed_band_eq,equalized_raw,equalized_smoothed,target";
        AutoEqCsv.Measurement o = AutoEqCsv.parse(csv(older, false));
        assertEquals(m.freqHz.length, o.freqHz.length);
        assertEquals(m.rawDb[3], o.rawDb[3], 0);
        // a file without a target column still gives the measurement
        String noTarget = "frequency,raw\n" + csv("x", true).substring(3).replaceAll("(?m)^([^,]+),([^,]+),.*$", "$1,$2");
        AutoEqCsv.Measurement nt = AutoEqCsv.parse(noTarget);
        assertNotNull(nt);
        assertFalse(nt.hasTarget());
    }

    @Test
    public void csvRejectsJunkAndSkipsBadRows() {
        assertNull(AutoEqCsv.parse(null));
        assertNull(AutoEqCsv.parse(""));
        assertNull(AutoEqCsv.parse("hello,world\n1,2\n"));
        assertNull(AutoEqCsv.parse("frequency,smoothed\n20,1\n"));                 // no raw column
        assertNull(AutoEqCsv.parse("frequency,raw,target\n20,1,2\n30,1,2\n"));     // far too few rows
        StringBuilder sb = new StringBuilder("frequency,raw,target\n");
        for (int i = 0; i < 40; i++) sb.append(20 + i * 10).append(",1.5,2.5\n");
        sb.append("garbage,row,here\n").append("5,1,1\n").append("1000,NaN,1\n").append("\n");   // bad / out of order / NaN
        AutoEqCsv.Measurement m = AutoEqCsv.parse(sb.toString());
        assertEquals(40, m.freqHz.length);
    }

    @Test
    public void resamplesInLogFrequency() {
        double[] f = {100, 1000, 10000}, y = {0, 10, 0};
        double[] g = {50, 100, Math.sqrt(100 * 1000), 1000, 10000, 20000};
        double[] r = AutoEqCsv.resample(f, y, g);
        assertEquals(0.0, r[0], 0);                 // clamped below the data
        assertEquals(0.0, r[1], 1e-12);
        assertEquals(5.0, r[2], 1e-9);              // geometric midpoint is halfway
        assertEquals(10.0, r[3], 1e-12);
        assertEquals(0.0, r[4], 1e-12);
        assertEquals(0.0, r[5], 0);                 // clamped above
    }

    // ------------------------------------------------------------------ codec

    @Test
    public void codecRoundTripsAwkwardValues() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("bluetooth.eqEnabled", "true");
        m.put("bluetooth.autoEqProfile", "Preamp: -6.3 dB\nFilter 1: ON LSC Fc 105 Hz Gain 6.3 dB Q 0.7\r\n");
        m.put("usb.name", "back\\slash = equals \u00B7 \u00FC\u00E9 \u65E5\u672C");
        m.put("wired.empty", "");
        Map<String, String> back = KvCodec.decode(KvCodec.encode(m));
        assertEquals(m, back);
        Map<String, String> junk = KvCodec.decode("no equals\n=novalue\nbad key=1\nok=fine\n\u0000\n");
        assertEquals(1, junk.size());
        assertEquals("fine", junk.get("ok"));
        assertTrue(KvCodec.decode(null).isEmpty());
        assertTrue(KvCodec.encode(Collections.<String, String>singletonMap("bad key", "x")).isEmpty());
    }

    @Test
    public void measurementUrlAndExportText() {
        assertEquals("https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/oratory1990/over-ear/AKG%20K701/AKG%20K701.csv",
                AutoEqIndex.measurementUrl("oratory1990/over-ear/AKG%20K701"));
        assertNull(AutoEqIndex.measurementUrl("../../etc/passwd"));
        assertNull(AutoEqIndex.measurementUrl("a/b"));
        assertNull(AutoEqIndex.measurementUrl(null));
        // export keeps every filter (beyond the profile cap) and re-parses to the same first filters
        AutoEqProfile big = AutoEqParser.parse(HD600, "x").getProfile();
        EffectiveEq e = EffectiveEq.build(big, 1f, big, ISO, BASS, true, 0f, 0f, false, 48000);
        String text = e.toText();
        assertEquals(30, text.split("\n").length - 1);          // 10 + 10 + 10 filters (preamp line excluded)
        assertTrue(text.startsWith("Preamp: -12.6 dB\nFilter 1: ON LSC Fc 105 Hz Gain 6.3 dB Q 0.7\n"));
        assertEquals(big.filters().get(0), AutoEqParser.parse(text, "y").getProfile().filters().get(0));
    }
}
