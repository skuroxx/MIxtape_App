package com.example.data.plugin

import com.example.audio.AudioQualityProfile

/**
 * Tells a real high-quality stream from a low-grade one (muxed video's audio, HE-AAC, or a low bitrate), so that
 * on High / Auto a low-grade answer is only used after the other engines had their turn.
 */
internal object StreamGrade {
    /** Opus 160 (itag 251) and AAC 128 (itag 140) sit above this; itag 139 / 249 / 250 and the usual itag 18 audio below. */
    const val MIN_HIGH_QUALITY_BPS = 96_000

    fun wantsBest(profile: AudioQualityProfile): Boolean =
        profile == AudioQualityProfile.HIGH || profile == AudioQualityProfile.AUTO

    /** [bitrateBps] 0 = unknown, which is not held against the stream. */
    fun isLow(muxed: Boolean, mimeType: String, bitrateBps: Int): Boolean {
        val mime = mimeType.lowercase()
        if (mime.contains("flac") || mime.contains("alac") || mime.contains("eac3") || mime.contains("ec-3")) return false
        return muxed || mime.contains("mp4a.40.5") || mime.contains("mp4a.40.29") ||
            bitrateBps in 1 until MIN_HIGH_QUALITY_BPS
    }

    fun isLow(source: ResolvedPlaybackSource): Boolean = isLow(
        source.transport == StreamTransportKind.PROGRESSIVE_MUXED,
        source.candidate.mimeType,
        source.candidate.bitrateBps
    )
}
