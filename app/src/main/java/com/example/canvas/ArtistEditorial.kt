package com.example.canvas

import androidx.compose.runtime.Immutable

/**
 * Artist-level editorial media fetched from Apple Music's catalog (`artists/{id}?extend=editorialVideo,editorialArtwork`).
 *
 * Distinct from song Canvas/motion artwork: this is the artist's own animated hero banner/video,
 * matching SimpMusic's `ArtistEditorial` / `ArtistMotion` architecture.
 */
@Immutable
data class ArtistEditorial(
    val artistName: String,
    val squareVideoUrl: String? = null,
    val tallVideoUrl: String? = null,
    val wideVideoUrl: String? = null,
    val heroImageUrl: String? = null,
    /** Stylized artist wordmark/logo image from Apple Music `editorialArtwork` (e.g. brandLogo / contentLogo). */
    val logoUrl: String? = null,
    val logoAccentHex: String? = null
) {
    val hasVideo: Boolean
        get() = !squareVideoUrl.isNullOrBlank() || !tallVideoUrl.isNullOrBlank() || !wideVideoUrl.isNullOrBlank()

    fun toCanvasArtwork(preferPortrait: Boolean = true): CanvasArtwork? {
        val urlAndAspect = if (preferPortrait) {
            tallVideoUrl?.let { it to 0.75f }
                ?: squareVideoUrl?.let { it to 1.0f }
                ?: wideVideoUrl?.let { it to (16f / 9f) }
        } else {
            wideVideoUrl?.let { it to (16f / 9f) }
                ?: squareVideoUrl?.let { it to 1.0f }
                ?: tallVideoUrl?.let { it to 0.75f }
        }
        return urlAndAspect?.let { (url, aspect) ->
            CanvasArtwork(videoUrl = url, aspectRatio = aspect, source = "apple-artist")
        }
    }
}
