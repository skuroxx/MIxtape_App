package com.example.audio.autoeq;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads AutoEq's {@code ParametricEQ.txt} (Equalizer APO syntax):
 * <pre>
 * Preamp: -6.2 dB
 * Filter 1: ON LSC Fc 105 Hz Gain 5.5 dB Q 0.70
 * Filter 2: ON PK Fc 3150 Hz Gain -4.1 dB Q 2.00
 * Filter 3: ON HSC Fc 10000 Hz Gain -2.0 dB Q 0.70
 * </pre>
 * Tolerant of CRLF, a BOM, case, a missing filter number, comma decimals and extra lines; never throws on bad input.
 * Anything it cannot honour is reported in {@link Result#getWarnings()} instead of being silently misapplied.
 */
public final class AutoEqParser {
    private AutoEqParser() {}

    /** Longest text accepted (real profiles are about 1 KB). */
    public static final int MAX_CHARS = 64 * 1024;

    private static final String NUM = "[-+]?(?:\\d+(?:[.,]\\d*)?|[.,]\\d+)(?:[eE][-+]?\\d+)?";
    private static final Pattern PREAMP =
            Pattern.compile("^preamp\\s*:\\s*(" + NUM + ")\\s*(?:db)?\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern FILTER =
            Pattern.compile("^filter(?:\\s*\\d+)?\\s*:\\s*(on|off)\\s+([a-z]+)\\b(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern FC = Pattern.compile("\\bfc\\s+(" + NUM + ")", Pattern.CASE_INSENSITIVE);
    private static final Pattern GAIN = Pattern.compile("\\bgain\\s+(" + NUM + ")", Pattern.CASE_INSENSITIVE);
    private static final Pattern Q = Pattern.compile("\\bq\\s+(" + NUM + ")", Pattern.CASE_INSENSITIVE);
    private static final Pattern BW_OCT = Pattern.compile("\\bbw\\s+oct\\s+(" + NUM + ")", Pattern.CASE_INSENSITIVE);
    private static final Pattern BW_HZ = Pattern.compile("\\bbw\\s+hz\\s+(" + NUM + ")", Pattern.CASE_INSENSITIVE);

    static final float MIN_HZ = 10f, MAX_HZ = 40000f, MAX_GAIN_DB = 24f, MIN_Q = 0.1f, MAX_Q = 20f;
    private static final float SHELF_DEFAULT_Q = 0.7071f; // 12 dB/oct, what LS / HS mean without a Q

    /** Outcome of a parse: either a profile (possibly with warnings) or an error message. */
    public static final class Result {
        private final AutoEqProfile profile;
        private final List<String> warnings;
        private final String error;

        private Result(AutoEqProfile profile, List<String> warnings, String error) {
            this.profile = profile;
            this.warnings = Collections.unmodifiableList(warnings);
            this.error = error;
        }

        /** The parsed profile, or null when {@link #getError()} is set. */
        public AutoEqProfile getProfile() { return profile; }
        public List<String> getWarnings() { return warnings; }
        /** Human-readable reason the text is unusable, or null on success. */
        public String getError() { return error; }
    }

    public static Result parse(String text, String name) {
        List<String> warnings = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) return fail("The profile is empty.", warnings);
        if (text.length() > MAX_CHARS) return fail("That text is too large to be an AutoEq profile.", warnings);

        String profileName = (name == null || name.trim().isEmpty()) ? "AutoEq profile" : name.trim();
        Float preamp = null;
        List<AutoEqFilter> filters = new ArrayList<>();
        boolean sawGraphic = false;
        int skippedOver = 0;

        String[] lines = text.split("\\r?\\n|\\r");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (i == 0 && !line.isEmpty() && line.charAt(0) == '\uFEFF') line = line.substring(1);
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) continue;

            Matcher pm = PREAMP.matcher(line);
            if (pm.matches()) {
                Double v = number(pm.group(1));
                if (v == null) {
                    warnings.add("Ignored an unreadable preamp value.");
                } else {
                    float p = (float) (double) v;
                    if (p < -60f || p > 30f) {
                        warnings.add("Preamp " + AutoEqProfile.num(p) + " dB is out of range and was limited.");
                        p = Math.max(-60f, Math.min(30f, p));
                    }
                    preamp = p;
                }
                continue;
            }
            if (line.regionMatches(true, 0, "graphiceq", 0, 9)) {
                sawGraphic = true;
                continue;
            }
            Matcher fm = FILTER.matcher(line);
            if (!fm.matches()) continue; // headings, "Device:", markdown ... not ours
            if (fm.group(1).equalsIgnoreCase("off")) continue;

            String token = fm.group(2).toUpperCase(Locale.ROOT);
            AutoEqFilter.Type type = typeOf(token);
            if (type == null) {
                warnings.add("Skipped unsupported filter type " + token + ".");
                continue;
            }
            String rest = fm.group(3);
            Double fc = first(FC, rest), gain = first(GAIN, rest), q = first(Q, rest);
            if (q == null) {
                Double bwOct = first(BW_OCT, rest), bwHz = first(BW_HZ, rest);
                if (bwOct != null && bwOct > 0) {
                    double p = Math.pow(2.0, bwOct);
                    q = Math.sqrt(p) / (p - 1.0); // Q from bandwidth in octaves
                } else if (bwHz != null && bwHz > 0 && fc != null) {
                    q = fc / bwHz;
                }
            }
            if (fc == null || gain == null) {
                warnings.add("Skipped a " + token + " filter without Fc or Gain.");
                continue;
            }
            if (q == null) {
                if (type == AutoEqFilter.Type.PEAKING) {
                    warnings.add("A PK filter at " + AutoEqProfile.num((float) (double) fc) + " Hz had no Q; used 1.0.");
                    q = 1.0;
                } else {
                    q = (double) SHELF_DEFAULT_Q;
                }
            }
            if (!isFinite(fc) || !isFinite(gain) || !isFinite(q)) {
                warnings.add("Skipped a filter with a non-numeric value.");
                continue;
            }
            if (fc < MIN_HZ || fc > MAX_HZ) {
                warnings.add("Skipped a filter at " + AutoEqProfile.num((float) (double) fc) + " Hz (outside 10 Hz - 40 kHz).");
                continue;
            }
            float g = (float) (double) gain, qq = (float) (double) q;
            if (Math.abs(g) > MAX_GAIN_DB) {
                warnings.add("A filter gain of " + AutoEqProfile.num(g) + " dB was limited to " + (int) MAX_GAIN_DB + " dB.");
                g = Math.signum(g) * MAX_GAIN_DB;
            }
            if (qq < MIN_Q || qq > MAX_Q) {
                warnings.add("A filter Q of " + AutoEqProfile.num(qq) + " was limited to " + AutoEqProfile.num(MIN_Q) + " - " + (int) MAX_Q + ".");
                qq = Math.max(MIN_Q, Math.min(MAX_Q, qq));
            }
            if (filters.size() >= AutoEqProfile.MAX_FILTERS) {
                skippedOver++;
                continue;
            }
            filters.add(new AutoEqFilter(type, (float) (double) fc, g, qq));
        }

        if (skippedOver > 0) {
            warnings.add("Only the first " + AutoEqProfile.MAX_FILTERS + " filters were kept (" + skippedOver + " dropped).");
        }
        if (filters.isEmpty()) {
            return fail(sawGraphic
                    ? "This is a GraphicEQ profile. Use the ParametricEQ.txt file instead."
                    : "No usable filters found. Expected lines like \"Filter 1: ON PK Fc 1000 Hz Gain -3 dB Q 1\".", warnings);
        }

        boolean auto = preamp == null;
        float pre;
        if (auto) {
            // No preamp in the text: cut by the largest boost so the corrected signal cannot clip (0.1 dB steps, like AutoEq).
            float peak = AutoEqProfile.peakGainDb(filters, 48000);
            pre = peak > 0f ? -(float) (Math.ceil(peak * 10.0) / 10.0) : 0f;
            warnings.add("No Preamp line; set it to " + AutoEqProfile.num(pre) + " dB from the curve.");
        } else {
            pre = preamp;
        }
        return new Result(new AutoEqProfile(profileName, pre, auto, filters), warnings, null);
    }

    private static Result fail(String message, List<String> warnings) {
        return new Result(null, warnings, message);
    }

    private static AutoEqFilter.Type typeOf(String token) {
        switch (token) {
            case "PK": case "PEQ": case "MODAL": return AutoEqFilter.Type.PEAKING;
            case "LSC": case "LS": case "LSQ": return AutoEqFilter.Type.LOW_SHELF;
            case "HSC": case "HS": case "HSQ": return AutoEqFilter.Type.HIGH_SHELF;
            default: return null;
        }
    }

    private static Double first(Pattern p, String s) {
        Matcher m = p.matcher(s);
        return m.find() ? number(m.group(1)) : null;
    }

    private static Double number(String s) {
        try {
            return Double.parseDouble(s.replace(',', '.'));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean isFinite(Double d) {
        return d != null && !d.isNaN() && !d.isInfinite();
    }
}
