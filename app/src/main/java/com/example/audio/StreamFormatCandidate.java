package com.example.audio;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Immutable Java representation of a resolved InnerTubeX audio stream candidate.
 */
public final class StreamFormatCandidate {
    private final String url;
    private final int itag;
    private final String mimeType;
    private final int bitrateBps;
    private final int sampleRateHz;
    private final Double loudnessDb;
    private final long contentLengthBytes;
    private final long approxDurationMs;

    public StreamFormatCandidate(
            @NonNull String url,
            int itag,
            @NonNull String mimeType,
            int bitrateBps,
            int sampleRateHz,
            @Nullable Double loudnessDb,
            long contentLengthBytes,
            long approxDurationMs
    ) {
        this.url = url;
        this.itag = itag;
        this.mimeType = mimeType;
        this.bitrateBps = bitrateBps;
        this.sampleRateHz = sampleRateHz;
        this.loudnessDb = loudnessDb;
        this.contentLengthBytes = contentLengthBytes;
        this.approxDurationMs = approxDurationMs;
    }

    @NonNull
    public String getUrl() {
        return url;
    }

    public int getItag() {
        return itag;
    }

    @NonNull
    public String getMimeType() {
        return mimeType;
    }

    public int getBitrateBps() {
        return bitrateBps;
    }

    public int getSampleRateHz() {
        return sampleRateHz;
    }

    @Nullable
    public Double getLoudnessDb() {
        return loudnessDb;
    }

    public long getContentLengthBytes() {
        return contentLengthBytes;
    }

    public long getApproxDurationMs() {
        return approxDurationMs;
    }

    public boolean isAudioOnly() {
        return mimeType.toLowerCase(java.util.Locale.ROOT).startsWith("audio/");
    }

    @NonNull
    public String getCodecLabel() {
        String lower = mimeType.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("eac3-joc")) {
            return "DOLBY ATMOS";
        } else if (lower.contains("eac3") || lower.contains("ec-3")) {
            return "E-AC-3";
        } else if (lower.contains("flac")) {
            return "FLAC";
        } else if (lower.contains("wav") || lower.contains("aiff")) {
            return "WAV";
        } else if (lower.contains("opus")) {
            return "OPUS";
        } else if (lower.contains("mp4a") || lower.contains("aac")) {
            return "AAC";
        } else if (lower.contains("webm")) {
            return "WEBM";
        } else if (lower.contains("mp4")) {
            return "M4A";
        }
        return "AUDIO";
    }

    @NonNull
    public String getTechnicalBadge() {
        String codec = getCodecLabel();
        if (codec.equals("DOLBY ATMOS")) {
            // The addon does not report a bitrate, so none is shown rather than a guessed one.
            String khz = sampleRateHz > 0
                    ? (sampleRateHz % 1000 == 0
                        ? String.format(java.util.Locale.US, "%d kHz", sampleRateHz / 1000)
                        : String.format(java.util.Locale.US, "%.1f kHz", sampleRateHz / 1000.0))
                    : "";
            return "DOLBY ATMOS \u2022 E-AC-3 JOC" + (khz.isEmpty() ? "" : " \u2022 " + khz);
        }
        if (codec.equals("FLAC") || codec.equals("WAV")) {
            String khzLossless = sampleRateHz > 0
                    ? (sampleRateHz % 1000 == 0
                        ? String.format(java.util.Locale.US, "%d kHz", sampleRateHz / 1000)
                        : String.format(java.util.Locale.US, "%.1f kHz", sampleRateHz / 1000.0))
                    : "";
            boolean hiRes = sampleRateHz > 48_000;
            return codec + (khzLossless.isEmpty() ? "" : " • " + khzLossless) + " • " + (hiRes ? "HI-RES LOSSLESS" : "LOSSLESS");
        }
        int kbps = Math.max(1, bitrateBps / 1000);
        if (sampleRateHz > 0) {
            double khz = sampleRateHz / 1000.0;
            String khzText = (sampleRateHz % 1000 == 0)
                    ? String.format(java.util.Locale.US, "%d kHz", sampleRateHz / 1000)
                    : String.format(java.util.Locale.US, "%.1f kHz", khz);
            return getCodecLabel() + " • " + kbps + " kbps • " + khzText;
        }
        return getCodecLabel() + " • " + kbps + " kbps";
    }
}
