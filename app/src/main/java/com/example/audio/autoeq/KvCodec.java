package com.example.audio.autoeq;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tiny lossless text codec for a flat string map ({@code key=value} per line, values escaped), used to keep the
 * per-output EQ profiles in one preference. Unknown or malformed lines are ignored on decode.
 */
public final class KvCodec {
    private KvCodec() {}

    public static String encode(Map<String, String> map) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : map.entrySet()) {
            String k = e.getKey();
            if (k == null || k.isEmpty() || !validKey(k)) continue;
            sb.append(k).append('=').append(escape(e.getValue() == null ? "" : e.getValue())).append('\n');
        }
        return sb.toString();
    }

    public static Map<String, String> decode(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        if (text == null || text.length() > 1_000_000) return out;
        for (String line : text.split("\n", -1)) {
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String k = line.substring(0, eq);
            if (!validKey(k)) continue;
            out.put(k, unescape(line.substring(eq + 1)));
        }
        return out;
    }

    private static boolean validKey(String k) {
        for (int i = 0; i < k.length(); i++) {
            char c = k.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '.' || c == '_' || c == '-')) return false;
        }
        return true;
    }

    private static String escape(String v) {
        StringBuilder sb = new StringBuilder(v.length() + 8);
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '\\') sb.append("\\\\");
            else if (c == '\n') sb.append("\\n");
            else if (c == '\r') sb.append("\\r");
            else sb.append(c);
        }
        return sb.toString();
    }

    private static String unescape(String v) {
        if (v.indexOf('\\') < 0) return v;
        StringBuilder sb = new StringBuilder(v.length());
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '\\' && i + 1 < v.length()) {
                char n = v.charAt(++i);
                sb.append(n == 'n' ? '\n' : n == 'r' ? '\r' : n);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
