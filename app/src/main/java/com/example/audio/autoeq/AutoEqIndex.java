package com.example.audio.autoeq;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * AutoEq's catalogue ({@code results/INDEX.md}), parsed from lines such as
 * <pre>- [Sennheiser HD 650](./oratory1990/over-ear/Sennheiser%20HD%20650) by oratory1990
 * - [AKG K240 Studio](./crinacle/GRAS%2043AG-7%20over-ear/AKG%20K240%20Studio) by crinacle on GRAS 43AG-7</pre>
 * The structure (source, rig, form factor) is read from the link path, which is what the repository layout is
 * built on; the trailing "by ..." text is not needed. Search and URL building live here too, and every path is
 * validated so an entry can only ever point inside AutoEq's {@code results/} tree.
 */
public final class AutoEqIndex {

    public static final String RESULTS_BASE =
            "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/";
    public static final String INDEX_URL = RESULTS_BASE + "INDEX.md";

    /** One headphone measurement + target combination with a ready-made ParametricEQ.txt. */
    public static final class Entry {
        public final String name;
        public final String source;
        /** Measurement rig, e.g. "GRAS 43AG-7" or "711"; empty when the source has a single rig. */
        public final String rig;
        /** "over-ear", "in-ear", "earbud" or "". */
        public final String formFactor;
        /** URL-encoded {@code source/rig-and-type/folder}, exactly as written in the index. */
        final String path;

        Entry(String name, String source, String rig, String formFactor, String path) {
            this.name = name;
            this.source = source;
            this.rig = rig;
            this.formFactor = formFactor;
            this.path = path;
        }

        /** "Sennheiser HD 650 - oratory1990" (+ rig when it matters). */
        public String label() {
            return name + " \u00B7 " + source + (rig.isEmpty() ? "" : " (" + rig + ")");
        }

        /** The catalogue path ({@code source/rig-and-type/folder}); stored so the measurement can be found later. */
        public String path() {
            return path;
        }

        /** Where this entry's measurement CSV (raw response + target) lives. */
        public String measurementUrl() {
            return AutoEqIndex.measurementUrl(path);
        }

        /** Where this entry's ParametricEQ.txt lives; always inside {@link #RESULTS_BASE}. */
        public String profileUrl() {
            String folder = path.substring(path.lastIndexOf('/') + 1);
            return RESULTS_BASE + path + "/" + folder + "%20ParametricEQ.txt";
        }

        @Override
        public String toString() {
            return label();
        }
    }

    private final List<Entry> entries;
    private final String[] haystack; // compact lower-case "name source", parallel to entries

    private AutoEqIndex(List<Entry> entries) {
        this.entries = Collections.unmodifiableList(entries);
        this.haystack = new String[entries.size()];
        for (int i = 0; i < haystack.length; i++) {
            Entry e = entries.get(i);
            haystack[i] = compact(e.name + " " + e.source);
        }
    }

    public int size() {
        return entries.size();
    }

    public List<Entry> entries() {
        return entries;
    }

    /** Parses the markdown; lines that are not valid entries (headings, prose, unsafe paths) are skipped. */
    public static AutoEqIndex parse(String markdown) {
        List<Entry> out = new ArrayList<>();
        if (markdown != null) {
            int start = 0, n = markdown.length();
            while (start < n) {
                int nl = markdown.indexOf('\n', start);
                int end = nl < 0 ? n : nl;
                Entry e = parseLine(markdown, start, end);
                if (e != null) out.add(e);
                start = end + 1;
            }
        }
        return new AutoEqIndex(out);
    }

    private static Entry parseLine(String s, int from, int to) {
        while (to > from && (s.charAt(to - 1) == '\r' || s.charAt(to - 1) == ' ')) to--;
        if (to - from < 12 || !s.startsWith("- [", from)) return null;
        int sep = s.indexOf("](./", from);
        if (sep < 0 || sep >= to) return null;
        String name = s.substring(from + 3, sep).trim();
        // The path may itself contain ')' (e.g. "...(CIEM)"), so the link ends at the LAST ") by " on the line.
        String line = s.substring(from, to);
        int endInLine = line.lastIndexOf(") by ");
        int pathEnd = endInLine >= 0 ? from + endInLine : (s.charAt(to - 1) == ')' ? to - 1 : -1);
        if (pathEnd < 0 || pathEnd <= sep + 4) return null;
        String path = s.substring(sep + 4, pathEnd);
        if (name.isEmpty() || !safePath(path)) return null;

        String[] seg = path.split("/", -1);
        String source = decode(seg[0]);
        String mid = decode(seg[1]);
        String form = "";
        String rig = mid;
        for (String f : new String[]{"over-ear", "in-ear", "earbud"}) {
            if (mid.equals(f) || mid.endsWith(" " + f)) {
                form = f;
                rig = mid.substring(0, mid.length() - f.length()).trim();
                break;
            }
        }
        return new Entry(name, source, rig, form, path);
    }

    /** URL of the measurement CSV for a catalogue path, or null if the path is not a safe results/ path. */
    public static String measurementUrl(String path) {
        if (path == null || !safePath(path)) return null;
        String folder = path.substring(path.lastIndexOf('/') + 1);
        return RESULTS_BASE + path + "/" + folder + ".csv";
    }

    /**
     * A path is {@code source/rig-and-type/folder}: exactly three non-empty segments, no dot segments (also
     * when percent-encoded), no query/fragment/backslash/control characters, no scheme.
     */
    static boolean safePath(String path) {
        if (path.isEmpty() || path.length() > 300) return false;
        String[] seg = path.split("/", -1);
        if (seg.length != 3) return false;
        for (String part : seg) {
            if (part.isEmpty()) return false;
            for (int i = 0; i < part.length(); i++) {
                char c = part.charAt(i);
                if (c < 0x20 || c == 0x7F || c == '\\' || c == '?' || c == '#' || c == ':') return false;
            }
            String d = decode(part);
            if (d == null || d.isEmpty() || d.equals(".") || d.equals("..") || d.indexOf('/') >= 0 || d.indexOf('\\') >= 0) {
                return false;
            }
        }
        return true;
    }

    /** Percent-decoding that leaves '+' alone (it is literal in paths); null on malformed escapes. */
    static String decode(String s) {
        if (s.indexOf('%') < 0) return s;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '%') {
                if (i + 2 >= s.length()) return null; // truncated escape
                int hi = Character.digit(s.charAt(i + 1), 16), lo = Character.digit(s.charAt(i + 2), 16);
                if (hi < 0 || lo < 0) return null;
                bytes.write((hi << 4) | lo);
                i += 2;
            } else {
                byte[] b = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
                bytes.write(b, 0, b.length);
            }
        }
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------------------------------ search

    /** Letters and digits only, lower-case: "HD 650" and "hd650" compare equal. */
    static String compact(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }

    /**
     * Entries whose name+source contain every word of {@code query} (ignoring spaces, case and punctuation),
     * best first: exact and prefix matches, then shorter names, then the sources AutoEq itself recommends.
     */
    public List<Entry> search(String query, int limit) {
        if (query == null || limit <= 0) return Collections.emptyList();
        String[] words = query.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+");
        List<String> tokens = new ArrayList<>();
        for (String w : words) if (!w.isEmpty()) tokens.add(w);
        if (tokens.isEmpty()) return Collections.emptyList();
        String whole = compact(query);

        List<int[]> hits = new ArrayList<>(); // {index, score}
        for (int i = 0; i < haystack.length; i++) {
            String h = haystack[i];
            boolean all = true;
            for (String t : tokens) {
                if (!h.contains(t)) { all = false; break; }
            }
            if (!all) continue;
            Entry e = entries.get(i);
            String nameCompact = compact(e.name);
            int score = 0;
            if (nameCompact.equals(whole)) score += 1000;
            else if (nameCompact.startsWith(whole)) score += 500;
            else if (nameCompact.contains(whole)) score += 200;
            score -= Math.min(nameCompact.length(), 100); // shorter name = closer to what was typed
            score += sourcePriority(e) * 3;
            hits.add(new int[]{i, score});
        }
        Collections.sort(hits, (a, b) -> a[1] != b[1] ? Integer.compare(b[1], a[1]) : Integer.compare(a[0], b[0]));
        List<Entry> out = new ArrayList<>(Math.min(limit, hits.size()));
        for (int k = 0; k < hits.size() && k < limit; k++) out.add(entries.get(hits.get(k)[0]));
        return out;
    }

    /** AutoEq's own recommendation order (oratory1990, then crinacle on its calibrated rigs, ...). Heuristic. */
    static int sourcePriority(Entry e) {
        switch (e.source) {
            case "oratory1990": return 10;
            case "crinacle": return (e.rig.contains("GRAS") || e.rig.equals("711") || e.rig.contains("EARS")) ? 8 : 6;
            case "HypetheSonics": return 7;
            case "Rtings": return 5;
            case "Super Review": return 4;
            case "Innerfidelity": return 3;
            case "Headphone.com Legacy": return 1;
            default: return 2;
        }
    }
}
