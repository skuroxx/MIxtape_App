package com.example.audio;

import androidx.annotation.NonNull;

/**
 * Defines audio streaming quality profiles used by {@link AudioFormatSelector}
 * when choosing the optimal InnerTubeX adaptive audio stream.
 */
public enum AudioQualityProfile {
    // These map to what YouTube Music actually serves: Opus (itag 251, ~130-160 kbps), AAC (itag 140, 128 kbps),
    // Opus 70 / 50 kbps (itag 250 / 249) and HE-AAC 48 kbps (itag 139). There is no lossless tier.
    AUTO("AUTO", "Auto", 144_000, "Highest quality on Wi-Fi, ~128 kbps on mobile data"),
    HIGH("HIGH", "High", 256_000, "Best available: Opus ~160 kbps or AAC 128 kbps+"),
    BALANCED("BALANCED", "Normal", 144_000, "About 128 kbps (AAC / Opus)"),
    DATA_SAVER("DATA_SAVER", "Data saver", 64_000, "About 50\u201370 kbps Opus, roughly a third of the data");

    private final String id;
    private final String displayName;
    private final int targetBitrateBps;
    private final String subtitle;

    AudioQualityProfile(
            @NonNull String id,
            @NonNull String displayName,
            int targetBitrateBps,
            @NonNull String subtitle
    ) {
        this.id = id;
        this.displayName = displayName;
        this.targetBitrateBps = targetBitrateBps;
        this.subtitle = subtitle;
    }

    @NonNull
    public String getId() {
        return id;
    }

    @NonNull
    public String getDisplayName() {
        return displayName;
    }

    public int getTargetBitrateBps() {
        return targetBitrateBps;
    }

    @NonNull
    public String getSubtitle() {
        return subtitle;
    }

    @NonNull
    public static AudioQualityProfile fromId(String id) {
        if (id == null) {
            return HIGH;
        }
        for (AudioQualityProfile profile : values()) {
            if (profile.id.equalsIgnoreCase(id)) {
                return profile;
            }
        }
        return HIGH;
    }
}
