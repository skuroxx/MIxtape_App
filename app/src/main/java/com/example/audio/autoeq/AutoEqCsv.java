package com.example.audio.autoeq;

import java.util.Arrays;
import java.util.Locale;

/**
 * The measurement behind an AutoEq profile ({@code <name>.csv} next to its ParametricEQ.txt): the headphone's
 * measured response ("raw") and the target it was corrected towards. Columns are found by header name, because
 * the column order differs between AutoEq versions.
 */
public final class AutoEqCsv {
    private AutoEqCsv() {}

    public static final int MAX_LINES = 5000;

    public static final class Measurement {
        public final double[] freqHz;
        public final double[] rawDb;
        /** Same length as the others; all NaN when the file has no target column. */
        public final double[] targetDb;

        Measurement(double[] f, double[] r, double[] t) {
            freqHz = f;
            rawDb = r;
            targetDb = t;
        }

        public boolean hasTarget() {
            return targetDb.length > 0 && !Double.isNaN(targetDb[0]);
        }
    }

    /** Returns null if the text is not a usable measurement. Never throws. */
    public static Measurement parse(String csv) {
        if (csv == null || csv.isEmpty() || csv.length() > 2_000_000) return null;
        String[] lines = csv.split("\\r?\\n|\\r");
        int iFreq = -1, iRaw = -1, iTarget = -1, header = -1;
        for (int i = 0; i < lines.length && i < 5; i++) {
            String[] cols = lines[i].trim().split(",");
            for (int c = 0; c < cols.length; c++) {
                String name = cols[c].trim().toLowerCase(Locale.ROOT);
                if (name.equals("frequency")) iFreq = c;
                else if (name.equals("raw")) iRaw = c;
                else if (name.equals("target")) iTarget = c;
            }
            if (iFreq >= 0) { header = i; break; }
        }
        if (header < 0 || iRaw < 0) return null;

        int cap = Math.min(lines.length, MAX_LINES);
        double[] f = new double[cap], r = new double[cap], t = new double[cap];
        int n = 0;
        for (int i = header + 1; i < lines.length && n < cap; i++) {
            String[] c = lines[i].trim().split(",");
            if (c.length <= Math.max(iFreq, Math.max(iRaw, iTarget))) continue;
            try {
                double fv = Double.parseDouble(c[iFreq].trim());
                double rv = Double.parseDouble(c[iRaw].trim());
                double tv = iTarget >= 0 ? Double.parseDouble(c[iTarget].trim()) : Double.NaN;
                if (!(fv > 0) || Double.isInfinite(fv) || Double.isNaN(rv) || Double.isInfinite(rv)) continue;
                if (n > 0 && fv <= f[n - 1]) continue; // keep strictly increasing
                f[n] = fv; r[n] = rv; t[n] = tv; n++;
            } catch (NumberFormatException ignored) {
                // a malformed row is skipped, not fatal
            }
        }
        if (n < 20) return null;
        return new Measurement(Arrays.copyOf(f, n), Arrays.copyOf(r, n), Arrays.copyOf(t, n));
    }

    /** Linear interpolation of {@code y(f)} (in log-frequency) onto {@code grid}; clamps outside the data range. */
    public static double[] resample(double[] f, double[] y, double[] grid) {
        double[] out = new double[grid.length];
        int j = 0;
        for (int i = 0; i < grid.length; i++) {
            double g = grid[i];
            if (g <= f[0]) { out[i] = y[0]; continue; }
            if (g >= f[f.length - 1]) { out[i] = y[y.length - 1]; continue; }
            while (j + 1 < f.length - 1 && f[j + 1] < g) j++;
            while (j > 0 && f[j] > g) j--;
            double a = Math.log(f[j]), b = Math.log(f[j + 1]);
            double u = (Math.log(g) - a) / (b - a);
            out[i] = y[j] + (y[j + 1] - y[j]) * u;
        }
        return out;
    }
}
