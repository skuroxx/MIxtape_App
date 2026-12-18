package com.example.audio.autoeq;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * An AutoEq headphone correction: a preamp plus up to {@link #MAX_FILTERS} peaking / shelf filters.
 * Immutable, with value equality, so it can live inside the sound engine's config.
 */
public final class AutoEqProfile {
    /** AutoEq's own profiles use 10 filters at most; this leaves room for hand-edited ones. */
    public static final int MAX_FILTERS = 16;

    public final String name;
    public final float preampDb;
    /** True when the source text had no Preamp line and {@link #preampDb} was computed from the curve. */
    public final boolean preampAuto;
    private final List<AutoEqFilter> filters;

    public AutoEqProfile(String name, float preampDb, boolean preampAuto, List<AutoEqFilter> filters) {
        this.name = name == null ? "" : name;
        this.preampDb = preampDb;
        this.preampAuto = preampAuto;
        List<AutoEqFilter> copy = new ArrayList<>(filters);
        if (copy.size() > MAX_FILTERS) copy = new ArrayList<>(copy.subList(0, MAX_FILTERS));
        this.filters = Collections.unmodifiableList(copy);
    }

    public List<AutoEqFilter> filters() {
        return filters;
    }

    /**
     * Largest gain of the whole filter cascade (preamp excluded), in dB, scanned over 20 Hz - 20 kHz.
     * Used to derive a clipping-safe preamp when a pasted profile has none.
     */
    public static float peakGainDb(List<AutoEqFilter> filters, int sampleRate) {
        if (filters.isEmpty()) return 0f;
        double best = -1e9;
        final int steps = 600;
        double fMin = 20.0, fMax = Math.min(20000.0, sampleRate * 0.45);
        for (int i = 0; i <= steps; i++) {
            double f = fMin * Math.pow(fMax / fMin, i / (double) steps);
            best = Math.max(best, cascadeGainDb(filters, f, sampleRate));
        }
        for (AutoEqFilter flt : filters) { // a narrow peak can sit between grid points: check the centres too
            if (flt.freqHz >= fMin && flt.freqHz <= fMax) best = Math.max(best, cascadeGainDb(filters, flt.freqHz, sampleRate));
        }
        return (float) best;
    }

    /** Magnitude response of the filter cascade at {@code hz}, in dB (RBJ biquads, as the native engine uses). */
    static double cascadeGainDb(List<AutoEqFilter> filters, double hz, int sampleRate) {
        double db = 0;
        for (AutoEqFilter f : filters) {
            if (f.freqHz >= sampleRate * 0.45 || Math.abs(f.gainDb) < 0.05f) continue; // the engine skips these too
            double[] c = biquad(f, sampleRate);
            double w = 2 * Math.PI * hz / sampleRate;
            double cw = Math.cos(w), sw = Math.sin(w), c2 = Math.cos(2 * w), s2 = Math.sin(2 * w);
            double nr = c[0] + c[1] * cw + c[2] * c2, ni = -(c[1] * sw + c[2] * s2);
            double dr = 1 + c[3] * cw + c[4] * c2, di = -(c[3] * sw + c[4] * s2);
            double mag2 = (nr * nr + ni * ni) / (dr * dr + di * di);
            db += 10 * Math.log10(mag2);
        }
        return db;
    }

    /** {b0, b1, b2, a1, a2} normalised by a0 - the same RBJ cookbook design as dsp/stages.cpp. */
    static double[] biquad(AutoEqFilter f, int sampleRate) {
        double a = Math.pow(10, f.gainDb / 40.0);
        double w0 = 2 * Math.PI * f.freqHz / sampleRate;
        double cw = Math.cos(w0);
        double alpha = Math.sin(w0) / (2.0 * f.q);
        double b0, b1, b2, a0, a1, a2;
        switch (f.type) {
            case LOW_SHELF: {
                double beta = 2 * Math.sqrt(a) * alpha;
                b0 = a * ((a + 1) - (a - 1) * cw + beta);
                b1 = 2 * a * ((a - 1) - (a + 1) * cw);
                b2 = a * ((a + 1) - (a - 1) * cw - beta);
                a0 = (a + 1) + (a - 1) * cw + beta;
                a1 = -2 * ((a - 1) + (a + 1) * cw);
                a2 = (a + 1) + (a - 1) * cw - beta;
                break;
            }
            case HIGH_SHELF: {
                double beta = 2 * Math.sqrt(a) * alpha;
                b0 = a * ((a + 1) + (a - 1) * cw + beta);
                b1 = -2 * a * ((a - 1) + (a + 1) * cw);
                b2 = a * ((a + 1) + (a - 1) * cw - beta);
                a0 = (a + 1) - (a - 1) * cw + beta;
                a1 = 2 * ((a - 1) - (a + 1) * cw);
                a2 = (a + 1) - (a - 1) * cw - beta;
                break;
            }
            default: {
                b0 = 1 + alpha * a;
                b1 = -2 * cw;
                b2 = 1 - alpha * a;
                a0 = 1 + alpha / a;
                a1 = -2 * cw;
                a2 = 1 - alpha / a;
            }
        }
        return new double[]{b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0};
    }

    /**
     * The same correction at a fraction of its intensity ({@code strength} 0..1, NaN = full).
     *
     * Only the filter GAINS (in dB) are interpolated between "flat" and the full profile; frequencies, Q values and
     * filter types never change, so the shape of every correction stays where the profile's author put it. The
     * preamp is re-derived from the scaled curve so that the headroom the author left (preamp minus the curve's
     * peak) shrinks in proportion: full strength reproduces the original preamp exactly, 0 gives no change at all.
     * Multiplying the preamp by the strength instead would let a partly-scaled boost clip.
     */
    public AutoEqProfile withStrength(float strength, int sampleRate) {
        float s = Float.isNaN(strength) ? 1f : Math.max(0f, Math.min(1f, strength));
        if (s >= 1f) return this;
        List<AutoEqFilter> scaled = new ArrayList<>(filters.size());
        for (AutoEqFilter f : filters) {
            scaled.add(new AutoEqFilter(f.type, f.freqHz, f.gainDb * s, f.q));
        }
        float peakFull = peakGainDb(filters, sampleRate);
        float peakScaled = peakGainDb(scaled, sampleRate);
        float headroom = -preampDb - peakFull; // what the profile's author left above the curve's peak
        float pre = s == 0f ? 0f : -(peakScaled + s * headroom);
        return new AutoEqProfile(name, pre, preampAuto, scaled);
    }

    /** Canonical AutoEq / Equalizer APO text, readable by {@link AutoEqParser}. */
    public String toText() {
        StringBuilder sb = new StringBuilder();
        sb.append("Preamp: ").append(num(preampDb)).append(" dB\n");
        int n = 1;
        for (AutoEqFilter f : filters) {
            sb.append("Filter ").append(n++).append(": ON ").append(f).append('\n');
        }
        return sb.toString();
    }

    /** At most 3 decimals, trailing zeros removed ("105", "5.5", "0.7"). Locale-independent. */
    static String num(float v) {
        String s = String.format(Locale.US, "%.3f", v);
        if (s.indexOf('.') >= 0) {
            int end = s.length();
            while (end > 0 && s.charAt(end - 1) == '0') end--;
            if (end > 0 && s.charAt(end - 1) == '.') end--;
            s = s.substring(0, end);
        }
        return s.equals("-0") ? "0" : s;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AutoEqProfile)) return false;
        AutoEqProfile p = (AutoEqProfile) o;
        return Float.compare(preampDb, p.preampDb) == 0
                && preampAuto == p.preampAuto
                && name.equals(p.name)
                && filters.equals(p.filters);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, preampDb, preampAuto, filters);
    }

    @Override
    public String toString() {
        return "AutoEqProfile{" + name + ", preamp " + num(preampDb) + " dB, " + filters.size() + " filters}";
    }
}
