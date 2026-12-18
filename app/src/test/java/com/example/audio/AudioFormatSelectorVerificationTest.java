package com.example.audio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.Test;

/** Verifies which stream the selector picks for every profile on the formats YouTube Music really serves. */
public class AudioFormatSelectorVerificationTest {

    private static StreamFormatCandidate c(int itag, String mime, int bps, int hz) {
        return new StreamFormatCandidate("https://s/" + itag, itag, mime, bps, hz, null, 1L, 1L);
    }

    private static final String OPUS = "audio/webm; codecs=\"opus\"";
    private static final String AAC = "audio/mp4; codecs=\"mp4a.40.2\"";
    private static final String HEAAC = "audio/mp4; codecs=\"mp4a.40.5\"";

    /** itag 249 / 250 / 251 (Opus), 140 (AAC 128), 139 (HE-AAC 48). */
    private static List<StreamFormatCandidate> real() {
        return Arrays.asList(
                c(249, OPUS, 55_000, 48_000), c(250, OPUS, 70_000, 48_000), c(251, OPUS, 160_000, 48_000),
                c(140, AAC, 128_000, 44_100), c(139, HEAAC, 48_000, 22_050));
    }

    private static int pick(AudioQualityProfile p) {
        StreamFormatCandidate s = AudioFormatSelector.selectBestStream(real(), p);
        assertNotNull(s);
        return s.getItag();
    }

    @Test public void highTakesTheBestOpus() { assertEquals(251, pick(AudioQualityProfile.HIGH)); }

    @Test public void autoNeverPicksAnArbitraryBitrate() {
        // AUTO used to be missing from the scoring switch, so every Opus tied and the lowest could win
        assertEquals(251, pick(AudioQualityProfile.AUTO));
    }

    @Test public void balancedStaysNear128kbps() {
        int itag = pick(AudioQualityProfile.BALANCED);
        assertTrue("picked " + itag, itag == 251 || itag == 140);
    }

    @Test public void dataSaverTakesTheSmallestHealthyStream() {
        int itag = pick(AudioQualityProfile.DATA_SAVER);
        assertTrue("picked " + itag, itag == 249 || itag == 250);
    }

    @Test public void emptyAndUrlLessCandidatesGiveNull() {
        assertNull(AudioFormatSelector.selectBestStream(new ArrayList<StreamFormatCandidate>(), AudioQualityProfile.HIGH));
        List<StreamFormatCandidate> noUrl = Arrays.asList(new StreamFormatCandidate("", 1, OPUS, 1, 1, null, 1L, 1L));
        assertNull(AudioFormatSelector.selectBestStream(noUrl, AudioQualityProfile.HIGH));
    }

    @Test public void selectionDoesNotDependOnTheDeviceLanguage() {
        Locale old = Locale.getDefault();
        try {
            for (Locale l : new Locale[]{Locale.forLanguageTag("tr-TR"), Locale.forLanguageTag("az-AZ"), Locale.ENGLISH}) {
                Locale.setDefault(l);
                List<StreamFormatCandidate> upper = Arrays.asList(
                        c(1, "AUDIO/WEBM; CODECS=\"OPUS\"", 160_000, 48_000),
                        c(2, "AUDIO/MP4; CODECS=\"MP4A.40.2\"", 128_000, 44_100));
                StreamFormatCandidate s = AudioFormatSelector.selectBestStream(upper, AudioQualityProfile.HIGH);
                assertNotNull(l.toString(), s);
                assertEquals(l.toString(), 1, s.getItag());
                assertTrue(l.toString(), s.isAudioOnly());
            }
        } finally {
            Locale.setDefault(old);
        }
    }

    @Test public void normalizationGainIsClampedAndSafeOnBadInput() {
        assertEquals(0f, AudioFormatSelector.computeNormalizationGainDb(null, -14), 0f);
        assertEquals(0f, AudioFormatSelector.computeNormalizationGainDb(Double.NaN, -14), 0f);
        // Implausible metadata (beyond +-20 dB) is ignored, as in SimpMusic, not clamped.
        assertEquals(0f, AudioFormatSelector.computeNormalizationGainDb(40.0, -14), 0f);
        assertEquals(0f, AudioFormatSelector.computeNormalizationGainDb(-40.0, -14), 0f);
        assertEquals(0f, AudioFormatSelector.computeNormalizationGainDb(20.01, -14), 0f);
        // Exactly at the +-20 dB edge it still applies, then Mixtape's own +-10 dB safety clamp.
        assertEquals(-10f, AudioFormatSelector.computeNormalizationGainDb(20.0, -14), 0f);
        assertEquals(10f, AudioFormatSelector.computeNormalizationGainDb(-20.0, -14), 0f);
        assertEquals(1.0f, AudioFormatSelector.computeNormalizedVolume(-6.0, -14), 0f);
    }

    @Test public void bogusLoudnessMetadataNeverMutesPlayback() {
        // computeNormalizedVolume is a linear volume multiplier: "ignore the metadata" must be unity, never 0 (silence).
        assertEquals(1.0f, AudioFormatSelector.computeNormalizedVolume(40.0, -14), 0f);
        assertEquals(1.0f, AudioFormatSelector.computeNormalizedVolume(-40.0, -14), 0f);
        assertEquals(1.0f, AudioFormatSelector.computeNormalizedVolume(20.01, -14), 0f);
        assertEquals(1.0f, AudioFormatSelector.computeNormalizedVolume(Double.POSITIVE_INFINITY, -14), 0f);
        assertEquals(1.0f, AudioFormatSelector.computeNormalizedVolume(Double.NaN, -14), 0f);
        assertEquals(1.0f, AudioFormatSelector.computeNormalizedVolume(null, -14), 0f);
        // Exactly +20 dB is still plausible metadata and is attenuated down to the 0.25 floor.
        assertEquals(0.25f, AudioFormatSelector.computeNormalizedVolume(20.0, -14), 0f);
        // Non-finite gain input is ignored too.
        assertEquals(0f, AudioFormatSelector.computeNormalizationGainDb(Double.POSITIVE_INFINITY, -14), 0f);
        assertEquals(0f, AudioFormatSelector.computeNormalizationGainDb(Double.NEGATIVE_INFINITY, -14), 0f);
        // In-range values still produce the documented gain.
        assertEquals(5.5f, AudioFormatSelector.computeNormalizationGainDb(-5.5, -14), 0.01f);
        assertEquals(-4.0f, AudioFormatSelector.computeNormalizationGainDb(4.0, -14), 0.01f);
    }
}
