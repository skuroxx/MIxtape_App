package com.example.audio.autoeq;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

/** Fixtures are real AutoEq output / index lines (retrieved from the live repository and public mirrors). */
public class AutoEqTest {

    // Sennheiser HD 600, crinacle, as published by AutoEq
    private static final String HD600 =
            "Preamp: -6.3 dB\n"
                    + "Filter 1: ON LSC Fc 105 Hz Gain 6.3 dB Q 0.70\n"
                    + "Filter 2: ON PK Fc 10000 Hz Gain 4.4 dB Q 0.75\n"
                    + "Filter 3: ON PK Fc 157 Hz Gain -2.1 dB Q 0.77\n"
                    + "Filter 4: ON PK Fc 1298 Hz Gain -1.8 dB Q 1.90\n"
                    + "Filter 5: ON PK Fc 3326 Hz Gain -2.1 dB Q 3.51\n"
                    + "Filter 6: ON HSC Fc 10000 Hz Gain -3.5 dB Q 0.70\n"
                    + "Filter 7: ON PK Fc 4394 Hz Gain 1.4 dB Q 6.00\n"
                    + "Filter 8: ON PK Fc 57 Hz Gain 0.7 dB Q 4.58\n"
                    + "Filter 9: ON PK Fc 5637 Hz Gain -1.7 dB Q 5.98\n"
                    + "Filter 10: ON PK Fc 6413 Hz Gain 1.7 dB Q 5.98\n";

    // Sennheiser HD 650, oratory1990
    private static final String HD650 =
            "Preamp: -6.1 dB\n"
                    + "Filter 1: ON LSC Fc 105 Hz Gain 6.4 dB Q 0.70\n"
                    + "Filter 2: ON PK Fc 8800 Hz Gain 5.1 dB Q 1.42\n";

    private static AutoEqProfile ok(String text) {
        AutoEqParser.Result r = AutoEqParser.parse(text, "t");
        assertNull(r.getError(), r.getError());
        assertNotNull(r.getProfile());
        return r.getProfile();
    }

    // ------------------------------------------------------------------ parser

    @Test
    public void parsesRealTenFilterProfile() {
        AutoEqProfile p = ok(HD600);
        assertEquals(-6.3, p.preampDb, 1e-6);
        assertFalse(p.preampAuto);
        assertEquals(10, p.filters().size());
        AutoEqFilter f0 = p.filters().get(0);
        assertEquals(AutoEqFilter.Type.LOW_SHELF, f0.type);
        assertEquals(105.0, f0.freqHz, 0);
        assertEquals(6.3, f0.gainDb, 1e-6);
        assertEquals(0.7, f0.q, 1e-6);
        assertEquals(AutoEqFilter.Type.HIGH_SHELF, p.filters().get(5).type);
        AutoEqFilter last = p.filters().get(9);
        assertEquals(AutoEqFilter.Type.PEAKING, last.type);
        assertEquals(6413.0, last.freqHz, 0);
        assertEquals(5.98, last.q, 1e-6);
    }

    @Test
    public void parsesShortProfile() {
        AutoEqProfile p = ok(HD650);
        assertEquals(2, p.filters().size());
        assertEquals(-6.1, p.preampDb, 1e-6);
    }

    @Test
    public void textRoundTripIsLossless() {
        AutoEqProfile p = ok(HD600);
        AutoEqProfile again = ok(p.toText());
        assertEquals(p.preampDb, again.preampDb, 0);
        assertEquals(p.filters(), again.filters());
        assertTrue(p.toText().startsWith("Preamp: -6.3 dB\nFilter 1: ON LSC Fc 105 Hz Gain 6.3 dB Q 0.7\n"));
    }

    @Test
    public void toleratesCrlfBomCaseAndMissingNumbers() {
        String messy = "\uFEFF# exported\r\n\r\npreamp: -4,5 db\r\nFILTER: on pk fc 1000 hz gain 3 db q 2\r\n"
                + "Filter 7 : ON hsc Fc 9000 Hz Gain -2.5 dB Q 0.7\r\nFilter 3: OFF PK Fc 300 Hz Gain 9 dB Q 1\r\nrandom words\r\n";
        AutoEqProfile p = ok(messy);
        assertEquals(-4.5, p.preampDb, 1e-6);
        assertEquals(2, p.filters().size());          // the OFF filter is not applied
        assertEquals(AutoEqFilter.Type.HIGH_SHELF, p.filters().get(1).type);
    }

    @Test
    public void bandwidthInOctavesBecomesQ() {
        AutoEqProfile p = ok("Preamp: -1 dB\nFilter 1: ON PK Fc 1000 Hz Gain 3 dB BW Oct 1\n");
        assertEquals(Math.sqrt(2.0), p.filters().get(0).q, 1e-4);     // 1 octave -> Q = sqrt(2)
        AutoEqProfile hz = ok("Preamp: -1 dB\nFilter 1: ON PK Fc 1000 Hz Gain 3 dB BW Hz 500\n");
        assertEquals(2.0, hz.filters().get(0).q, 1e-4);
    }

    @Test
    public void missingPreampIsDerivedFromTheCurve() {
        AutoEqParser.Result r = AutoEqParser.parse("Filter 1: ON PK Fc 1000 Hz Gain 6 dB Q 1\n", "x");
        assertNull(r.getError());
        AutoEqProfile p = r.getProfile();
        assertTrue(p.preampAuto);
        assertEquals(-6.0, p.preampDb, 0.11);          // cut by the largest boost
        assertFalse(r.getWarnings().isEmpty());
        // a cut-only curve needs no preamp
        assertEquals(0.0, ok("Filter 1: ON PK Fc 1000 Hz Gain -6 dB Q 1\n").preampDb, 0);
    }

    @Test
    public void autoPreampForShelfAndRealProfileIsSensible() {
        float shelf = AutoEqProfile.peakGainDb(
                java.util.Collections.singletonList(new AutoEqFilter(AutoEqFilter.Type.LOW_SHELF, 105f, 6f, 0.7f)), 48000);
        assertEquals(6.0, shelf, 0.1);
        // AutoEq's own preamp for HD 600 is -6.3 dB; the curve's real peak must be in that neighbourhood
        float peak = AutoEqProfile.peakGainDb(ok(HD600).filters(), 48000);
        assertTrue("peak " + peak, peak > 5.5f && peak < 7.5f);
    }

    @Test
    public void reportsWhatItCannotHonour() {
        AutoEqParser.Result r = AutoEqParser.parse(
                "Preamp: -3 dB\nFilter 1: ON LP Fc 100 Hz\nFilter 2: ON PK Fc 5 Hz Gain 3 dB Q 1\n"
                        + "Filter 3: ON PK Fc 1000 Hz Gain 40 dB Q 99\nFilter 4: ON PK Fc 2000 Hz\n", "x");
        assertNull(r.getError());
        List<AutoEqFilter> f = r.getProfile().filters();
        assertEquals(1, f.size());                      // only the clamped one survives
        assertEquals(24.0, f.get(0).gainDb, 0);
        assertEquals(20.0, f.get(0).q, 0);
        assertEquals(5, r.getWarnings().size());        // LP, 5 Hz, gain clamp, Q clamp, missing Gain
        assertTrue(r.getWarnings().get(0).contains("LP"));
        assertTrue(r.getWarnings().get(4).contains("without Fc or Gain"));
    }

    @Test
    public void capsFilterCount() {
        StringBuilder sb = new StringBuilder("Preamp: -2 dB\n");
        for (int i = 0; i < 40; i++) sb.append("Filter ").append(i + 1).append(": ON PK Fc ").append(100 + i * 50).append(" Hz Gain 1 dB Q 1\n");
        AutoEqParser.Result r = AutoEqParser.parse(sb.toString(), "x");
        assertEquals(AutoEqProfile.MAX_FILTERS, r.getProfile().filters().size());
        assertEquals(100.0, r.getProfile().filters().get(0).freqHz, 0);   // keeps the first (most important) ones
    }

    @Test
    public void garbageNeverThrows() {
        String[] bad = {null, "", "   ", "hello world", "GraphicEQ: 20 -1; 100 2", "Preamp: loud\nFilter: ON PK Fc x Hz Gain y dB Q z",
                "Filter 1: ON PK Fc NaN Hz Gain 3 dB Q 1", new String(new char[AutoEqParser.MAX_CHARS + 1]).replace('\0', 'a')};
        for (String b : bad) {
            AutoEqParser.Result r = AutoEqParser.parse(b, "x");
            assertNull(r.getProfile());
            assertNotNull(r.getError());
        }
        assertTrue(AutoEqParser.parse("GraphicEQ: 20 -1", "x").getError().contains("ParametricEQ"));
    }

    // ------------------------------------------------------------------ index

    // Verbatim lines from raw.githubusercontent.com/.../results/INDEX.md (incl. awkward ones), plus prose lines.
    private static final String INDEX =
            "# Index\nThis is a list of all equalization profiles. Target is in parentheses if there are results with multiple targets\nfrom the same source.\n\n"
                    + "- [64 Audio A12t (CIEM)](./crinacle/711%20in-ear/64%20Audio%20A12t%20(CIEM)) by crinacle on 711\n"
                    + "- [Alpha Omega Omega on-off-off)](./Super%20Review/in-ear/Alpha%20Omega%20Omega%20on-off-off)) by Super Review\n"
                    + "- [7Hz Salnotes Dioko](./Ted's%20Squig%20Hoard/in-ear/7Hz%20Salnotes%20Dioko) by Ted's Squig Hoard\n"
                    + "- [A\u00FCR Audio Aure](./Kazi/in-ear/A%C3%BCR%20Audio%20Aure) by Kazi\n"
                    + "- [Audeze LCD-1](./crinacle/EARS%20+%20711%20over-ear/Audeze%20LCD-1) by crinacle on EARS + 711\n"
                    + "- [1MORE Quad Driver](./HypetheSonics/Bruel%20&%20Kjaer%205128%20in-ear/1MORE%20Quad%20Driver) by HypetheSonics on Bruel & Kjaer 5128\n"
                    + "- [AfterShokz Aeropex](./Rtings/HMS%20II.3%20earbud/AfterShokz%20Aeropex) by Rtings on HMS II.3\n"
                    + "- [AKG K701](./oratory1990/over-ear/AKG%20K701) by oratory1990\n"
                    + "- [AKG K701](./crinacle/GRAS%2043AG-7%20over-ear/AKG%20K701) by crinacle on GRAS 43AG-7\n"
                    + "- [AKG K701](./Auriculares%20Argentina/over-ear/AKG%20K701) by Auriculares Argentina\n"
                    + "- [AKG K701](./Rtings/HMS%20II.3%20over-ear/AKG%20K701) by Rtings on HMS II.3\n"
                    + "- [AKG K701](./Innerfidelity/over-ear/AKG%20K701) by Innerfidelity\n"
                    + "- [AKG K701](./Headphone.com%20Legacy/over-ear/AKG%20K701) by Headphone.com Legacy\n"
                    + "- [AKG K701 (sample A)](./Innerfidelity/over-ear/AKG%20K701%20(sample%20A)) by Innerfidelity\n"
                    + "- [AKG K702](./oratory1990/over-ear/AKG%20K702) by oratory1990\n"
                    + "- [AKG K702 65th Anniversary Edition](./oratory1990/over-ear/AKG%20K702%2065th%20Anniversary%20Edition) by oratory1990\n"
                    + "- [AKG K712 (Dekoni sheepskin earpads)](./oratory1990/over-ear/AKG%20K712%20(Dekoni%20sheepskin%20earpads)) by oratory1990\n"
                    + "- [Beats Studio Buds +](./Rtings/HMS%20II.3%20in-ear/Beats%20Studio%20Buds%20+) by Rtings on HMS II.3\n"
                    // hostile / malformed lines must be ignored
                    + "- [Evil](./../../etc/passwd) by x\n- [Evil2](./%2e%2e/oratory1990/AKG%20K701) by x\n- [Evil3](./a/b/c/d) by x\n"
                    + "- [Evil4](./a/b/c?x=1) by x\n- [Evil5](https://evil.example/x) by x\n- [NoPath]() by x\n- not a list line\n";

    @Test
    public void parsesIndexIncludingAwkwardLines() {
        AutoEqIndex idx = AutoEqIndex.parse(INDEX);
        assertEquals(18, idx.size());               // the 7 hostile / malformed / prose lines were skipped
        AutoEqIndex.Entry ciem = idx.search("A12t", 5).get(0);
        assertEquals("64 Audio A12t (CIEM)", ciem.name);
        assertEquals("crinacle", ciem.source);
        assertEquals("711", ciem.rig);
        assertEquals("in-ear", ciem.formFactor);
        assertEquals("https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/crinacle/711%20in-ear/"
                + "64%20Audio%20A12t%20(CIEM)/64%20Audio%20A12t%20(CIEM)%20ParametricEQ.txt", ciem.profileUrl());
        assertEquals("Alpha Omega Omega on-off-off)", idx.search("Alpha Omega", 3).get(0).name);
        assertEquals("Ted's Squig Hoard", idx.search("dioko", 3).get(0).source);
        assertEquals("EARS + 711", idx.search("LCD-1", 3).get(0).rig);
        assertEquals("Bruel & Kjaer 5128", idx.search("quad driver", 3).get(0).rig);
        assertEquals("earbud", idx.search("aeropex", 3).get(0).formFactor);
        assertEquals("A\u00FCR Audio Aure", idx.search("aure", 3).get(0).name);
        assertTrue(idx.search("studio buds", 3).get(0).profileUrl().endsWith("/Beats%20Studio%20Buds%20+/Beats%20Studio%20Buds%20+%20ParametricEQ.txt"));
    }

    @Test
    public void everyUrlStaysInsideTheResultsTree() {
        for (AutoEqIndex.Entry e : AutoEqIndex.parse(INDEX).entries()) {
            String u = e.profileUrl();
            assertTrue(u, u.startsWith(AutoEqIndex.RESULTS_BASE));
            assertFalse(u, u.substring(AutoEqIndex.RESULTS_BASE.length()).contains(".."));
            assertTrue(u, u.endsWith("%20ParametricEQ.txt"));
        }
    }

    @Test
    public void searchRanksSensibly() {
        AutoEqIndex idx = AutoEqIndex.parse(INDEX);
        List<AutoEqIndex.Entry> r = idx.search("akg k701", 20);
        assertEquals(7, r.size());                          // six K701 + the "(sample A)" one
        assertEquals("oratory1990", r.get(0).source);       // the recommended source first
        assertEquals("crinacle", r.get(1).source);
        assertEquals("AKG K701 (sample A)", r.get(6).name); // longer name last
        assertEquals(r, idx.search("AKGK701", 20));         // spacing / case do not matter
        assertEquals(r, idx.search("  akg   K-701 ", 20));
        assertEquals(3, idx.search("akg k701", 3).size());  // limit honoured
        assertEquals("AKG K702", idx.search("k702", 5).get(0).name);   // exact before "65th Anniversary"
        assertTrue(idx.search("zzzz", 5).isEmpty());
        assertTrue(idx.search("", 5).isEmpty());
        assertTrue(idx.search("akg", 0).isEmpty());
        assertTrue(idx.search(null, 5).isEmpty());
        assertEquals(0, AutoEqIndex.parse(null).size());
    }

    @Test
    public void bigIndexParsesAndSearchesQuickly() {
        StringBuilder sb = new StringBuilder("# Index\n");
        for (int i = 0; i < 20000; i++) {
            sb.append("- [Brand ").append(i).append(" Model](./oratory1990/over-ear/Brand%20").append(i).append("%20Model) by oratory1990\n");
        }
        long t0 = System.nanoTime();
        AutoEqIndex idx = AutoEqIndex.parse(sb.toString());
        long parseMs = (System.nanoTime() - t0) / 1_000_000;
        assertEquals(20000, idx.size());
        t0 = System.nanoTime();
        List<AutoEqIndex.Entry> r = idx.search("brand 1999", 10);
        long searchMs = (System.nanoTime() - t0) / 1_000_000;
        assertEquals("Brand 1999 Model", r.get(0).name);
        System.out.println("  20k entries: parse " + parseMs + " ms, search " + searchMs + " ms");
        assertTrue("parse " + parseMs, parseMs < 2000);
        assertTrue("search " + searchMs, searchMs < 500);
    }
}
