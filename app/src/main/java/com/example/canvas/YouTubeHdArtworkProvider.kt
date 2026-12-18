package com.example.canvas

import com.example.audio.TrackMetadataFormatter

/**
 * Fallback static HD provider that upscales YouTube Music thumbnail URLs
 * (e.g. w120-h120, w544-h544, s544) to high-resolution w1200-h1200 or maxresdefault.
 */
class YouTubeHdArtworkProvider : HdArtworkProvider {

    override val name = "youtube_hd"

    override suspend fun fetch(query: CanvasQuery, fallbackUrl: String): Result<String?> = suspendRunCatching {
        if (fallbackUrl.isBlank()) return@suspendRunCatching null

        // 1. Target w1200-h1200
        val upscaled = TrackMetadataFormatter.upscaleArtworkUrl(fallbackUrl, 1200)
        if (upscaled.isNotBlank() && upscaled != fallbackUrl) {
            return@suspendRunCatching upscaled
        }

        // 2. Video thumbnail maxresdefault
        if (fallbackUrl.contains("ytimg.com/vi/")) {
            val videoId = fallbackUrl.substringAfter("ytimg.com/vi/").substringBefore("/")
            if (videoId.isNotBlank()) {
                return@suspendRunCatching "https://i.ytimg.com/vi/$videoId/maxresdefault.jpg"
            }
        }

        fallbackUrl
    }
}
