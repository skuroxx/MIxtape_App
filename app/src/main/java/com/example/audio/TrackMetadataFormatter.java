package com.example.audio;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * Pure Java formatting helpers for music durations, artwork URLs, and track metadata.
 */
public final class TrackMetadataFormatter {

    private TrackMetadataFormatter() {
    }

    @NonNull
    public static String formatDurationMs(long durationMs) {
        if (durationMs <= 0L) {
            return "0:00";
        }
        long totalSeconds = durationMs / 1000L;
        return formatDurationSeconds((int) totalSeconds);
    }

    @NonNull
    public static String formatDurationSeconds(int totalSeconds) {
        if (totalSeconds <= 0) {
            return "0:00";
        }
        int hours = totalSeconds / 3600;
        int minutes = (totalSeconds % 3600) / 60;
        int seconds = totalSeconds % 60;
        if (hours > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%d:%02d", minutes, seconds);
    }

    /**
     * Upgrades YouTube Music square thumbnail URLs (e.g. w120-h120) to crisp high-res artwork.
     */
    @NonNull
    public static String upscaleArtworkUrl(@Nullable String rawUrl, int targetSizePx) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) {
            return "";
        }
        String clean = rawUrl.trim();
        if (clean.contains("googleusercontent.com") || clean.contains("ggpht.com")) {
            String updated = clean.replaceAll("=w\\d+-h\\d+[^\\s]*", "=w" + targetSizePx + "-h" + targetSizePx + "-l90-rj")
                    .replaceAll("=s\\d+[^\\s]*", "=s" + targetSizePx + "-l90-rj");
            if (updated.equals(clean) && !clean.contains("=w") && !clean.contains("=s") && !clean.contains("?")) {
                return clean + "=w" + targetSizePx + "-h" + targetSizePx + "-l90-rj";
            }
            return updated;
        }
        return clean;
    }

    /** Channel-style names become the artist: "Adele - Topic" -> "Adele", "AdeleVEVO" -> "Adele". */
    @NonNull
    public static String tidyArtist(@Nullable String raw) {
        if (raw == null) return "";
        String t = raw.trim().replaceAll("(?i)\\s*[-\u2013]\\s*topic$", "");
        t = t.replaceAll("(?i)(?<=[a-z0-9])VEVO$", "").replaceAll("(?i)\\s+(official|vevo)$", "");
        return t.trim();
    }

    @NonNull
    public static String joinArtists(@Nullable String primary, @Nullable String fallback) {
        if (primary != null && !primary.trim().isEmpty() && !primary.trim().equalsIgnoreCase("Unknown Artist")) {
            return tidyArtist(primary);
        }
        if (fallback != null && !fallback.trim().isEmpty() && !fallback.trim().equalsIgnoreCase("Unknown Artist")) {
            return tidyArtist(fallback);
        }
        return "Unknown Artist";
    }
}
