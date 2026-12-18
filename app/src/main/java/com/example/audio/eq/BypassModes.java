package com.example.audio.eq;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The three ways Mixtape can hand the samples through untouched, kept apart on purpose so that no screen ever blames
 * the wrong one:
 * <ul>
 * <li><b>Original quality</b>: a temporary master bypass. Nothing the user saved is changed or deleted.</li>
 * <li><b>Pure Direct</b> and <b>Bit-perfect</b>: audio modes the user chose and saved.</li>
 * </ul>
 * All user-facing wording about bypassing lives here, so every screen says the same, correct thing.
 */
public final class BypassModes {
    private BypassModes() {}

    public enum Mode {
        ORIGINAL_QUALITY("Original quality"),
        BIT_PERFECT("Bit-perfect"),
        PURE_DIRECT("Pure Direct");

        public final String label;

        Mode(String label) {
            this.label = label;
        }
    }

    /** Active modes, always in the order Original quality, Bit-perfect, Pure Direct. */
    public static List<Mode> active(boolean originalQuality, boolean bitPerfect, boolean pureDirect) {
        List<Mode> out = new ArrayList<>(3);
        if (originalQuality) out.add(Mode.ORIGINAL_QUALITY);
        if (bitPerfect) out.add(Mode.BIT_PERFECT);
        if (pureDirect) out.add(Mode.PURE_DIRECT);
        return Collections.unmodifiableList(out);
    }

    /** "Original quality", "Original quality + Pure Direct", ... Empty string when nothing is active. */
    public static String labels(List<Mode> modes) {
        StringBuilder sb = new StringBuilder();
        for (Mode m : modes) {
            if (sb.length() > 0) sb.append(" + ");
            sb.append(m.label);
        }
        return sb.toString();
    }

    /** "Original quality is on" / "Bit-perfect and Pure Direct are on". Empty when nothing is active. */
    public static String reason(List<Mode> modes) {
        int n = modes.size();
        if (n == 0) return "";
        if (n == 1) return modes.get(0).label + " is on";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append(i == n - 1 ? " and " : ", ");
            sb.append(modes.get(i).label);
        }
        return sb.append(" are on").toString();
    }

    /** One line for a control that is switched off by a bypass mode. Null when nothing is bypassing. */
    public static String offWhile(List<Mode> modes) {
        if (modes.isEmpty()) return null;
        return "Off while " + reason(modes) + " (your saved settings are kept)";
    }

    /** What the mode does, in words a user can act on. */
    public static String explain(Mode mode) {
        switch (mode) {
            case ORIGINAL_QUALITY:
                return "A temporary master bypass. It skips EQ and per-output profiles, AutoEq, loudness levelling, crossfade, "
                        + "sound effects, software volume and the audio visualizer, plays the best stream quality and asks for "
                        + "32-bit output (which needs a restart). Nothing you saved is changed or deleted; it all returns "
                        + "when you turn this off.";
            case BIT_PERFECT:
                return "Your saved USB mode: decoded samples reach the USB DAC unmodified. Like Pure Direct it skips EQ, "
                        + "preamp, loudness levelling, crossfade, software volume and the audio visualizer.";
            default:
                return "Your saved audio mode: skips EQ, preamp, loudness levelling, crossfade, software volume and the audio "
                        + "visualizer. It does not change the stream quality or the output format.";
        }
    }

    /** Explains how Original quality differs from the two saved modes (shown next to its switch). */
    public static String differenceNote() {
        return "Pure Direct and Bit-perfect are audio modes you set and keep. Original quality is a quick temporary bypass "
                + "on top of whatever you have set.";
    }
}
