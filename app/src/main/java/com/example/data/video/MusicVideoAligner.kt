package com.example.data.video

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import java.io.File

/** One audio stream to measure: where to download it and how fast it is, so the download can be bounded. */
data class AlignmentSource(val url: String, val headers: Map<String, String>, val bitrateBps: Int)

/**
 * Measures how a music video lines up with the song it belongs to. Official videos often start with an intro or
 * skit, so the video's clock is ahead of the song's by a few seconds; playing the video at the song's position then
 * shows the wrong picture. The result is what to ADD to a song position to get the matching video position.
 *
 * Both audio streams are downloaded for their first [SECONDS] seconds, reduced to onset envelopes and matched with
 * [estimateConsistentVideoOffsetMs]. Any failure, and any match that is not clearly right, gives null: no correction
 * is better than a wrong one.
 */
class MusicVideoAligner(private val http: OkHttpClient, private val cacheDir: File) {
    suspend fun measureOffsetMs(song: AlignmentSource, video: AlignmentSource): Long? = runCatching {
        coroutineScope {
            val reader = AudioEnvelopeReader(http, cacheDir)
            val songEnvelope = async { reader.read(song.url, song.headers, song.bitrateBps, SECONDS) }
            val videoEnvelope = async { reader.read(video.url, video.headers, video.bitrateBps, SECONDS) }
            val songOnsets = onsetEnvelope(songEnvelope.await())
            val videoOnsets = onsetEnvelope(videoEnvelope.await())
            estimateConsistentVideoOffsetMs(songOnsets, videoOnsets)
        }
    }.getOrNull()

    private companion object {
        /** Long enough for the overlap check (20 s) to hold even with a 30 s intro, short enough to download quickly. */
        const val SECONDS = 90
    }
}
