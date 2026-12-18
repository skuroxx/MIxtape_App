package com.example.audio.eq;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

public class BypassAndRouteTest {

    // ------------------------------------------------------------------ bypass wording

    @Test
    public void activeModesAreOrderedAndNamedCorrectly() {
        assertTrue(BypassModes.active(false, false, false).isEmpty());
        assertEquals("Original quality", BypassModes.labels(BypassModes.active(true, false, false)));
        assertEquals("Pure Direct", BypassModes.labels(BypassModes.active(false, false, true)));
        assertEquals("Bit-perfect", BypassModes.labels(BypassModes.active(false, true, false)));
        assertEquals("Original quality + Bit-perfect + Pure Direct", BypassModes.labels(BypassModes.active(true, true, true)));
    }

    @Test
    public void reasonSentencesNameExactlyTheModesThatAreOn() {
        assertEquals("Original quality is on", BypassModes.reason(BypassModes.active(true, false, false)));
        assertEquals("Pure Direct is on", BypassModes.reason(BypassModes.active(false, false, true)));
        assertEquals("Original quality and Pure Direct are on", BypassModes.reason(BypassModes.active(true, false, true)));
        assertEquals("Original quality, Bit-perfect and Pure Direct are on", BypassModes.reason(BypassModes.active(true, true, true)));
        assertEquals("", BypassModes.reason(BypassModes.active(false, false, false)));
    }

    @Test
    public void controlsNeverBlameTheWrongMode() {
        String oq = BypassModes.offWhile(BypassModes.active(true, false, false));
        assertTrue(oq, oq.contains("Original quality is on"));
        assertFalse(oq, oq.contains("Pure Direct") || oq.contains("Bit-perfect"));
        assertTrue(oq.contains("saved settings are kept"));
        String pd = BypassModes.offWhile(BypassModes.active(false, false, true));
        assertFalse(pd, pd.contains("Original quality"));
        assertNull(BypassModes.offWhile(BypassModes.active(false, false, false)));
    }

    @Test
    public void explanationsAreHonestAboutScope() {
        String oq = BypassModes.explain(BypassModes.Mode.ORIGINAL_QUALITY);
        for (String must : new String[]{"visualizer", "software volume", "crossfade", "AutoEq", "restart", "Nothing you saved is changed or deleted"}) {
            assertTrue(must, oq.contains(must));
        }
        // Pure Direct / Bit-perfect must not claim what only Original quality does
        String pd = BypassModes.explain(BypassModes.Mode.PURE_DIRECT);
        assertFalse(pd.contains("32-bit") && pd.contains("stream quality") && !pd.contains("does not change"));
        assertTrue(pd.contains("does not change the stream quality"));
        assertTrue(BypassModes.differenceNote().contains("temporary"));
    }

    // ------------------------------------------------------------------ 32-bit output status

    @Test
    public void flagBeingTrueIsNeverEnoughToClaimFloatIsActive() {
        // requested, player built with it, but the live track is 16-bit: must NOT say "active"
        OutputFormatStatus s = OutputFormatStatus.of(true, false, true, OutputFormatStatus.ENCODING_PCM_16BIT);
        assertFalse(s.restartNeeded);
        assertFalse(s.actualIsFloat());
        assertFalse(s.headline(), s.headline().contains("is active"));
        assertTrue(s.headline(), s.headline().contains("16-bit PCM"));
        // only a really-float track says active
        assertEquals("32-bit float output is active", OutputFormatStatus.of(true, false, true, OutputFormatStatus.ENCODING_PCM_FLOAT).headline());
        // no track yet
        assertTrue(OutputFormatStatus.of(true, false, true, 0).headline().contains("waiting for audio"));
    }

    @Test
    public void requestedAndForcedAreDistinct() {
        OutputFormatStatus forced = OutputFormatStatus.of(false, true, false, OutputFormatStatus.ENCODING_PCM_16BIT);
        assertFalse(forced.requested);
        assertTrue(forced.forcedByOriginalQuality);
        assertTrue(forced.desired);
        assertTrue(forced.requestedLine().endsWith("off"));
        assertTrue(forced.forcedLine().contains("yes"));
        assertTrue(forced.forcedLine().contains("setting is unchanged"));
        // already requested by the user: Original quality is not "forcing" anything
        OutputFormatStatus both = OutputFormatStatus.of(true, true, true, OutputFormatStatus.ENCODING_PCM_FLOAT);
        assertFalse(both.forcedByOriginalQuality);
        assertTrue(both.forcedLine().endsWith("no"));
    }

    @Test
    public void restartIsRequiredWhenThePlayerWasBuiltWithAnotherChoice() {
        // Original quality turned on after the player started without float: restart needed, and NOT "active"
        OutputFormatStatus on = OutputFormatStatus.of(false, true, false, OutputFormatStatus.ENCODING_PCM_16BIT);
        assertTrue(on.restartNeeded);
        assertEquals("Restart the app to switch to 32-bit output", on.headline());
        // turned off again while the player still runs float: restart needed to leave
        OutputFormatStatus off = OutputFormatStatus.of(false, false, true, OutputFormatStatus.ENCODING_PCM_FLOAT);
        assertTrue(off.restartNeeded);
        assertEquals("Restart the app to leave 32-bit output", off.headline());
        // no player yet: nothing to restart
        assertFalse(OutputFormatStatus.of(false, true, null, 0).restartNeeded);
        assertTrue(OutputFormatStatus.of(false, true, null, 0).playerLine().contains("will be used"));
    }

    @Test
    public void encodingNames() {
        assertEquals("24-bit PCM", OutputFormatStatus.encodingName(21));
        assertEquals("32-bit float", OutputFormatStatus.encodingName(4));
        assertEquals("encoding 99", OutputFormatStatus.encodingName(99));
    }

    // ------------------------------------------------------------------ routing

    private static final int SPEAKER = 2, A2DP = 8, WIRED = 4, USB_HEADSET = 22, HDMI = 9, BUILTIN_EARPIECE = 1;

    @Test
    public void androidSelectedRouteIsTrustedAndLabelled() {
        // phone with Bluetooth + speaker connected; Android says Bluetooth: believe Android, not our priority list
        RouteDecision.Route r = RouteDecision.decide(true, new int[]{A2DP}, new int[]{SPEAKER, A2DP, USB_HEADSET});
        assertEquals(RouteDecision.BLUETOOTH, r.kind);
        assertEquals(RouteDecision.Source.ANDROID_SELECTED, r.source);
        assertEquals(A2DP, r.activeType);
    }

    @Test
    public void olderAndroidIsLabelledInferredNeverConfirmed() {
        RouteDecision.Route r = RouteDecision.decide(false, null, new int[]{SPEAKER, A2DP, WIRED});
        assertEquals(RouteDecision.WIRED, r.kind);                       // wired > Bluetooth > speaker
        assertEquals(RouteDecision.Source.INFERRED, r.source);
        assertEquals(RouteDecision.USB, RouteDecision.decide(false, null, new int[]{WIRED, USB_HEADSET, A2DP}).kind);
        assertEquals(RouteDecision.BLUETOOTH, RouteDecision.decide(false, null, new int[]{SPEAKER, A2DP}).kind);
        // even if the caller passes Android's list on an old device, it is ignored
        assertEquals(RouteDecision.Source.INFERRED, RouteDecision.decide(false, new int[]{A2DP}, new int[]{SPEAKER, A2DP}).source);
    }

    @Test
    public void emptyOrUnusableAndroidAnswerFallsBackToInferenceAndSaysSo() {
        RouteDecision.Route empty = RouteDecision.decide(true, new int[0], new int[]{SPEAKER, WIRED});
        assertEquals(RouteDecision.Source.INFERRED, empty.source);
        assertEquals(RouteDecision.WIRED, empty.kind);
        // Android answered with a device we keep no profile for (HDMI): not trusted as a profile route
        RouteDecision.Route hdmi = RouteDecision.decide(true, new int[]{HDMI}, new int[]{BUILTIN_EARPIECE});
        assertEquals(RouteDecision.Source.INFERRED, hdmi.source);
        assertEquals(RouteDecision.SPEAKER, hdmi.kind);
    }

    @Test
    public void nothingReportedIsAssumedSpeaker() {
        RouteDecision.Route r = RouteDecision.decide(true, null, new int[]{HDMI});
        assertEquals(RouteDecision.SPEAKER, r.kind);
        assertEquals(RouteDecision.Source.ASSUMED, r.source);
        assertEquals(RouteDecision.Source.ASSUMED, RouteDecision.decide(false, null, null).source);
    }

    @Test
    public void typeMappingCoversEveryRelevantAndroidOutput() {
        int[] usb = {11, 12, 22}, wired = {3, 4, 5, 6, 19}, bt = {7, 8, 23, 26, 27, 30}, spk = {1, 2, 24};
        for (int t : usb) assertEquals(RouteDecision.USB, RouteDecision.kindOf(t));
        for (int t : wired) assertEquals(RouteDecision.WIRED, RouteDecision.kindOf(t));
        for (int t : bt) assertEquals(RouteDecision.BLUETOOTH, RouteDecision.kindOf(t));
        for (int t : spk) assertEquals(RouteDecision.SPEAKER, RouteDecision.kindOf(t));
        for (int t : new int[]{0, 9, 10, 13, 14, 15, 20, 21, 25, 28, 29, 31, 999}) assertNull("type " + t, RouteDecision.kindOf(t));
    }
}
