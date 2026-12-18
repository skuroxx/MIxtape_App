package com.example.audio;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Pure Java audio stream selection and loudness normalization engine.
 * Evaluates InnerTubeX adaptive formats to pick the best ExoPlayer-compatible audio stream
 * matching the user's {@link AudioQualityProfile}.
 */
public final class AudioFormatSelector {

    /** InnerTube loudnessDb beyond this magnitude is bogus metadata and must not drive any gain. */
    private static final double MAX_PLAUSIBLE_LOUDNESS_DB = 20.0;

    private AudioFormatSelector() {
    }

    /**
     * Selects the highest-scoring playable audio stream from InnerTubeX candidates.
     */
    @Nullable
    public static StreamFormatCandidate selectBestStream(
            @NonNull List<StreamFormatCandidate> candidates,
            @NonNull AudioQualityProfile profile
    ) {
        if (candidates.isEmpty()) {
            return null;
        }

        List<StreamFormatCandidate> audioOnly = new ArrayList<>();
        List<StreamFormatCandidate> fallback = new ArrayList<>();

        for (StreamFormatCandidate candidate : candidates) {
            if (candidate.getUrl().isEmpty()) {
                continue;
            }
            if (candidate.isAudioOnly()) {
                audioOnly.add(candidate);
            } else {
                fallback.add(candidate);
            }
        }

        List<StreamFormatCandidate> pool = audioOnly.isEmpty() ? fallback : audioOnly;
        if (pool.isEmpty()) {
            return null;
        }

        return Collections.max(pool, Comparator.comparingDouble(c -> scoreCandidate(c, profile)));
    }

    private static double scoreCandidate(
            @NonNull StreamFormatCandidate candidate,
            @NonNull AudioQualityProfile profile
    ) {
        double score = 0.0;
        String mime = candidate.getMimeType().toLowerCase(java.util.Locale.ROOT);

        // Prefer modern high-efficiency Opus, followed by universally supported AAC/M4A
        if (mime.contains("flac") || mime.contains("alac") || mime.contains("wav")) {
            score += profile == AudioQualityProfile.DATA_SAVER ? 0.0 : 400.0; // lossless wins unless data saver
        } else if (mime.contains("opus")) {
            score += 35.0;
        } else if (mime.contains("mp4a")) {
            score += 28.0;
        } else if (mime.startsWith("audio/")) {
            score += 15.0;
        }

        int bitrate = Math.max(candidate.getBitrateBps(), 32_000);
        int target = profile.getTargetBitrateBps();

        switch (profile) {
            case AUTO: // callers resolve AUTO to a concrete profile first; if it ever arrives, behave like HIGH, never arbitrary
            case HIGH:
                // Reward higher bitrates directly up to 320 kbps
                score += Math.min(bitrate / 1000.0, 320.0) * 0.5;
                break;
            case BALANCED:
                // Favor bitrates closest to 144 kbps
                double balancedDiffKbps = Math.abs(bitrate - target) / 1000.0;
                score += Math.max(0.0, 120.0 - balancedDiffKbps);
                break;
            case DATA_SAVER:
                // Favor lower bitrates near 64 kbps while avoiding ultra-low distortion
                double saverDiffKbps = Math.abs(bitrate - target) / 1000.0;
                score += Math.max(0.0, 110.0 - saverDiffKbps * 1.2);
                if (bitrate > 110_000) {
                    score -= 40.0;
                }
                break;
        }

        if (candidate.getSampleRateHz() >= 48_000) {
            score += 8.0;
        } else if (candidate.getSampleRateHz() >= 44_100) {
            score += 5.0;
        }

        return score;
    }

    /**
     * Computes a linear volume multiplier (0.25f..1.0f) to softly normalize loud tracks
     * toward studio replay gain (-14 LUFS default) based on InnerTube loudnessDb metadata.
     */
    public static float computeNormalizedVolume(@Nullable Double loudnessDb) {
        return computeNormalizedVolume(loudnessDb, -14);
    }

    /**
     * Computes a smooth perceptual linear volume gain targeting [targetLufs] (-14, -16, or -18 LUFS).
     * Positive loudnessDb means the master sits above -14 LUFS and is gently attenuated; negative
     * loudnessDb preserves headroom without harsh upward limiting.
     */
    public static float computeNormalizedVolume(@Nullable Double loudnessDb, int targetLufs) {
        if (loudnessDb == null || Double.isNaN(loudnessDb) || Double.isInfinite(loudnessDb)) {
            return 1.0f;
        }
        // SimpMusic (core MediaServiceHandlerImpl.mayBeNormalizeVolume): metadata outside +-20 dB is treated as
        // bogus and gets NO gain at all (unity volume), rather than being clamped into a still-large correction.
        if (Math.abs(loudnessDb) > MAX_PLAUSIBLE_LOUDNESS_DB) {
            return 1.0f;
        }
        int clampedTarget = Math.max(-20, Math.min(-10, targetLufs));
        // InnerTube loudnessDb is anchored at -14 LUFS; shifting target to -16 / -18 adds headroom attenuation.
        double targetDeltaDb = (-14.0) - clampedTarget; // e.g., target=-16 -> +2.0 dB more attenuation
        double effectiveExcessDb = loudnessDb + targetDeltaDb;
        if (effectiveExcessDb <= 0.0) {
            return 1.0f;
        }
        double linearGain = Math.pow(10.0, -effectiveExcessDb / 20.0);
        return (float) Math.max(0.25, Math.min(1.0, linearGain));
    }

    /**
     * Signed gain delta in dB (matching SimpMusic-style LoudnessEnhancer / DSP target gain)
     * so quiet tracks are boosted cleanly toward targetLufs while hot masters are tamed.
     */
    public static float computeNormalizationGainDb(@Nullable Double loudnessDb, int targetLufs) {
        if (loudnessDb == null || Double.isNaN(loudnessDb) || Double.isInfinite(loudnessDb)) {
            return 0f;
        }
        // Implausible metadata (|loudnessDb| > 20 dB) is ignored entirely, not clamped. Exactly +-20 still applies.
        if (Math.abs(loudnessDb) > MAX_PLAUSIBLE_LOUDNESS_DB) {
            return 0f;
        }
        int clampedTarget = Math.max(-20, Math.min(-10, targetLufs));
        // InnerTube loudnessDb is relative to -14 LUFS: negative means quieter than -14, positive means louder.
        double targetDeltaDb = clampedTarget - (-14.0);
        double gainDb = targetDeltaDb - loudnessDb;
        return (float) Math.max(-10.0, Math.min(10.0, gainDb));
    }
}
