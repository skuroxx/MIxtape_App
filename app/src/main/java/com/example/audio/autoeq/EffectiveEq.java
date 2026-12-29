package com.example.audio.autoeq;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The exact equalizer the audio engine is given, built in ONE place and used by both the engine publisher and the
 * response graph. That is what makes the graph a faithful picture of the applied filters rather than a separate
 * approximation: same list, same order, same gain, same skip rules (see {@link AutoEqProfile#cascadeGainDb}).
 *
 * Order: AutoEq correction (scaled by its strength), then the user's custom bands, then the preset's octave bands.
 */
public final class EffectiveEq {
    /** Must equal kMaxBands in dsp_types.h. */
    public static final int MAX_BANDS = 48;
    /** Peaking Q of the preset's octave bands (what the preset curves have always used). */
    public static final float PRESET_Q = 1.0f;

    /** Filters in the order the engine receives them (never more than {@link #MAX_BANDS}). */
    public final List<AutoEqFilter> filters;
    /** Total gain stage in dB: user preamp + loudness normalisation + the profiles' own preamps. */
    public final float gainDb;
    /** True when the engine's EQ must run (an EQ source is enabled); false = only the gain stage may apply. */
    public final boolean eqActive;
    /** Pure Direct / bit-perfect: the engine copies samples untouched, whatever else is set. */
    public final boolean bypass;

    private EffectiveEq(List<AutoEqFilter> filters, float gainDb, boolean eqActive, boolean bypass) {
        this.filters = Collections.unmodifiableList(filters);
        this.gainDb = gainDb;
        this.eqActive = eqActive;
        this.bypass = bypass;
    }

    /**
     * @param autoEq            installed AutoEq profile, or null when it is off
     * @param autoEqStrength    0..1 (NaN = 1)
     * @param custom            the user's custom parametric bands, or null when off
     * @param presetCentersHz   octave-band centres of the EQ preset (may be null)
     * @param presetGainsDb     the preset's gain at each centre; ignored unless {@code presetEnabled}
     * @param userPreampDb      the user's preamp setting
     * @param normalizationDb   loudness-normalisation gain for the current track
     * @param direct            Pure Direct / bit-perfect
     */
    public static EffectiveEq build(AutoEqProfile autoEq, float autoEqStrength, AutoEqProfile custom,
                                    float[] presetCentersHz, float[] presetGainsDb, boolean presetEnabled,
                                    float userPreampDb, float normalizationDb, boolean direct, int sampleRate) {
        if (direct) return new EffectiveEq(new ArrayList<AutoEqFilter>(), 0f, false, true);
        List<AutoEqFilter> out = new ArrayList<>();
        float gain = userPreampDb + normalizationDb;
        if (autoEq != null) {
            AutoEqProfile a = autoEq.withStrength(autoEqStrength, sampleRate);
            out.addAll(a.filters());
            gain += a.preampDb;
        }
        if (custom != null) {
            out.addAll(custom.filters());
            gain += custom.preampDb;
        }
        if (presetEnabled && presetCentersHz != null && presetGainsDb != null) {
            int n = Math.min(presetCentersHz.length, presetGainsDb.length);
            for (int i = 0; i < n; i++) {
                out.add(new AutoEqFilter(AutoEqFilter.Type.PEAKING, presetCentersHz[i], presetGainsDb[i], PRESET_Q));
            }
        }
        while (out.size() > MAX_BANDS) out.remove(out.size() - 1);
        return new EffectiveEq(out, gain, presetEnabled || autoEq != null || custom != null, false);
    }

    /** This EQ with [extra] filters after it. Unchanged while bypassed, so no bypass mode can be overridden. */
    public EffectiveEq withExtra(List<AutoEqFilter> extra) {
        if (bypass || extra.isEmpty()) return this;
        List<AutoEqFilter> out = new ArrayList<>(filters);
        out.addAll(extra);
        while (out.size() > MAX_BANDS) out.remove(out.size() - 1);
        return new EffectiveEq(out, gainDb, true, false);
    }

    /** Applied filter response (dB) at each frequency. The gain stage is a flat offset and is not included. */
    public double[] responseDb(double[] freqsHz, int sampleRate) {
        double[] r = new double[freqsHz.length];
        for (int i = 0; i < r.length; i++) {
            r[i] = bypass ? 0.0 : AutoEqProfile.cascadeGainDb(filters, freqsHz[i], sampleRate);
        }
        return r;
    }

    /** The applied EQ as Equalizer APO / AutoEq text (every filter, no 16-filter cap), for use in other apps. */
    public String toText() {
        StringBuilder sb = new StringBuilder("Preamp: ").append(AutoEqProfile.num(gainDb)).append(" dB\n");
        int n = 1;
        for (AutoEqFilter f : filters) sb.append("Filter ").append(n++).append(": ON ").append(f).append('\n');
        return sb.toString();
    }

    /** {@code n} log-spaced frequencies from {@code fMin} to {@code fMax} inclusive. */
    public static double[] logGrid(int n, double fMin, double fMax) {
        double[] g = new double[n];
        for (int i = 0; i < n; i++) g[i] = fMin * Math.pow(fMax / fMin, n == 1 ? 0 : i / (double) (n - 1));
        return g;
    }
}
