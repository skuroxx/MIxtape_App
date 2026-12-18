package com.example.data.plugin

import com.example.audio.AudioFormatSelector
import com.example.audio.AudioQualityProfile
import com.example.audio.StreamFormatCandidate
import com.example.data.pipepipe.PipePipeAudio
import com.example.data.pipepipe.PipePipeCallScope
import com.example.data.pipepipe.PipePipeExtractor
import com.example.data.pipepipe.PipePipeStreamSource
import com.example.security.SafeLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Last-resort stream module backed by PipePipeExtractor (the fork SimpMusic uses).
 *
 * It is registered AFTER InnerTubeX and never replaces it: [ModuleManager] only reaches it when InnerTubeX
 * could not produce a playable stream (or has been silent for the hedge delay). PipePipe returns no loudness figure,
 * so tracks it serves are normalised through the no-metadata fallback gain path.
 */
internal class PipePipeResolverModule(
    private val probe: (String, Map<String, String>) -> Boolean,
    private val source: PipePipeStreamSource = PipePipeExtractor
) : PlaybackResolverModule {

    override val id: String = "pipepipe_extractor"
    override val displayName: String = "PipePipe"
    override val priority: Int = 5

    override suspend fun initialize() {
        // Build the extractor off the playback path so the first fallback does not pay for it.
        withContext(Dispatchers.IO) { runCatching { source.warmUp() } }
    }

    override suspend fun resolve(videoId: String, profile: AudioQualityProfile): ResolvedPlaybackSource? {
        val streams = extract(videoId)
        if (streams.isEmpty()) return null

        val byUrl = streams.associateBy { it.url }
        val remaining = streams.map {
            StreamFormatCandidate(
                it.url, it.itag, it.mimeType, it.bitrateBps, it.sampleRate,
                null, it.contentLengthBytes, it.approxDurationMs
            )
        }.toMutableList()

        repeat(minOf(MAX_PROBES, remaining.size)) {
            val pick = AudioFormatSelector.selectBestStream(remaining, profile) ?: return@repeat
            remaining.remove(pick)
            val headers = playbackHeaders(byUrl[pick.url])
            if (probeSafely(pick.url, headers)) {
                SafeLog.i("PipePipe", "serving itag ${pick.itag} for $videoId")
                return ResolvedPlaybackSource(
                    playbackUri = pick.url,
                    mediaStreamUrl = pick.url,
                    candidate = pick,
                    headers = headers,
                    clientName = "PipePipe",
                    moduleId = id,
                    transport = StreamTransportKind.DIRECT_AUDIO
                )
            }
        }
        throw IllegalStateException("YouTube refused all PipePipe audio candidates.")
    }

    /**
     * PipePipe's extraction blocks a thread and ignores coroutine cancellation. When the caller is cancelled (the hedge
     * loser, a skipped track) the extraction's HTTP calls are aborted so the thread is released within moments instead of
     * running on for up to several 12 s requests.
     */
    private suspend fun extract(videoId: String): List<PipePipeAudio> {
        val scope = PipePipeCallScope()
        return coroutineScope {
            val work = async(Dispatchers.IO) {
                try {
                    Result.success(source.audioStreams(videoId, scope))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
            val result = try {
                work.await()
            } catch (c: CancellationException) {
                scope.cancel()
                throw c
            }
            result.getOrElse { e ->
                // We aborted the HTTP calls ourselves: that is a cancellation, not a failure of this module.
                if (scope.isCancelled) throw CancellationException("PipePipe extraction cancelled").apply { initCause(e) }
                throw IllegalStateException("PipePipe extraction failed: ${e.javaClass.simpleName}", e)
            }
        }
    }

    private fun probeSafely(url: String, headers: Map<String, String>): Boolean =
        try {
            probe(url, headers)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            false
        }

    private fun playbackHeaders(audio: PipePipeAudio?): Map<String, String> {
        val extra = audio?.headers.orEmpty()
        val merged = LinkedHashMap<String, String>()
        merged["User-Agent"] = WEB_USER_AGENT
        merged["Accept"] = "*/*"
        // Headers PipePipe attached to this URL win over the defaults, whatever their letter case.
        extra.forEach { (k, v) ->
            merged.keys.firstOrNull { it.equals(k, ignoreCase = true) }?.let { merged.remove(it) }
            merged[k] = v
        }
        return merged
    }

    private companion object {
        const val MAX_PROBES = 2
        const val WEB_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/74.0.3729.157 Safari/537.36"
    }
}
