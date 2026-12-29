package com.example.audio.eq;

import com.example.audio.autoeq.AutoEqFilter;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The "Studio Clarity" tone: a fixed, gentle curve applied on top of the user's EQ. It is EQ only (no exciter, widening
 * or compression). Its boosts stay under HeadroomPlanner.EQ_ALLOWANCE_DB, so on its own it does not lower the volume.
 */
public final class StudioClarity {
    private StudioClarity() {}

    public static final List<AutoEqFilter> FILTERS = Collections.unmodifiableList(Arrays.asList(
            new AutoEqFilter(AutoEqFilter.Type.LOW_SHELF, 80f, 1.5f, 0.7f),      // depth
            new AutoEqFilter(AutoEqFilter.Type.PEAKING, 300f, -2f, 1f),          // less low-mid mud
            new AutoEqFilter(AutoEqFilter.Type.PEAKING, 3500f, 1.5f, 0.9f),      // presence
            new AutoEqFilter(AutoEqFilter.Type.HIGH_SHELF, 10000f, 2f, 0.7f)     // air
    ));

    /** The same curve with every gain scaled: 1 is the standard tone. Headroom is planned from the result. */
    public static List<AutoEqFilter> filters(float strength) {
        if (strength == 1f) return FILTERS;
        return Arrays.asList(
                new AutoEqFilter(AutoEqFilter.Type.LOW_SHELF, 80f, 1.5f * strength, 0.7f),
                new AutoEqFilter(AutoEqFilter.Type.PEAKING, 300f, -2f * strength, 1f),
                new AutoEqFilter(AutoEqFilter.Type.PEAKING, 3500f, 1.5f * strength, 0.9f),
                new AutoEqFilter(AutoEqFilter.Type.HIGH_SHELF, 10000f, 2f * strength, 0.7f)
        );
    }
}
