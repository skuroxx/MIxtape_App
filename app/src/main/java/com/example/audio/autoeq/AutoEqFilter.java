package com.example.audio.autoeq;

import java.util.Locale;

/** One correction filter of an AutoEq profile: peaking (PK), low shelf (LSC) or high shelf (HSC). */
public final class AutoEqFilter {

    /** {@link #code} matches the band type numbers of the native DSP core (dsp/params.h). */
    public enum Type {
        PEAKING(0, "PK"),
        LOW_SHELF(1, "LSC"),
        HIGH_SHELF(2, "HSC");

        public final int code;
        /** Token used by AutoEq / Equalizer APO text files. */
        public final String token;

        Type(int code, String token) {
            this.code = code;
            this.token = token;
        }
    }

    public final Type type;
    public final float freqHz;
    public final float gainDb;
    public final float q;

    public AutoEqFilter(Type type, float freqHz, float gainDb, float q) {
        this.type = type;
        this.freqHz = freqHz;
        this.gainDb = gainDb;
        this.q = q;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AutoEqFilter)) return false;
        AutoEqFilter f = (AutoEqFilter) o;
        return type == f.type
                && Float.compare(freqHz, f.freqHz) == 0
                && Float.compare(gainDb, f.gainDb) == 0
                && Float.compare(q, f.q) == 0;
    }

    @Override
    public int hashCode() {
        int h = type.hashCode();
        h = 31 * h + Float.hashCode(freqHz);
        h = 31 * h + Float.hashCode(gainDb);
        h = 31 * h + Float.hashCode(q);
        return h;
    }

    @Override
    public String toString() {
        return String.format(Locale.US, "%s Fc %s Hz Gain %s dB Q %s",
                type.token, AutoEqProfile.num(freqHz), AutoEqProfile.num(gainDb), AutoEqProfile.num(q));
    }
}
