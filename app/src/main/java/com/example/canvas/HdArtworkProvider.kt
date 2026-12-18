package com.example.canvas

/**
 * Contract for resolving pristine, ultra-high-definition static album cover artwork.
 * Distinct from [CanvasProvider] which resolves silent looping motion video.
 */
interface HdArtworkProvider {
    val name: String
    suspend fun fetch(query: CanvasQuery, fallbackUrl: String = ""): Result<String?>
}
