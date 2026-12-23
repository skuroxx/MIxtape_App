package com.example.data.plugin

import com.example.audio.AudioFormatSelector
import com.example.audio.AudioQualityProfile
import com.example.audio.StreamFormatCandidate
import com.example.data.innertune.InnerTuneApi

internal class InnerTunePlayerModule(
    private val probe: (String, Map<String, String>) -> Boolean
) : PlaybackResolverModule {

    override val id: String = "innertune_player"
    override val displayName: String = "InnerTune"
    override val priority: Int = 3

    override suspend fun resolve(videoId: String, profile: AudioQualityProfile): ResolvedPlaybackSource? {
        val response = InnerTuneApi.player(videoId).getOrThrow()
        if (response.playabilityStatus.status != "OK") {
            throw IllegalStateException(
                response.playabilityStatus.reason ?: "InnerTune: ${response.playabilityStatus.status}"
            )
        }
        val streaming = response.streamingData ?: return null
        val loudness = response.playerConfig?.audioConfig?.loudnessDb
        val remaining = streaming.adaptiveFormats
            .filter { it.isAudio && !it.url.isNullOrBlank() && it.url!!.startsWith("https://", true) }
            .map {
                StreamFormatCandidate(
                    it.url!!,
                    it.itag,
                    it.mimeType,
                    it.averageBitrate ?: it.bitrate,
                    it.audioSampleRate ?: 48_000,
                    it.loudnessDb ?: loudness,
                    it.contentLength ?: 0L,
                    it.approxDurationMs?.toLongOrNull() ?: 0L
                )
            }
            .filterNot { com.example.audio.isImplausibleBitrate(it.bitrateBps) }
            .toMutableList()

        repeat(minOf(3, remaining.size)) {
            val pick = AudioFormatSelector.selectBestStream(remaining, profile) ?: return@repeat
            remaining.remove(pick)
            val headers = headersForStreamUrl(pick.url)
            if (probe(pick.url, headers)) {
                return ResolvedPlaybackSource(
                    playbackUri = pick.url,
                    mediaStreamUrl = pick.url,
                    candidate = pick,
                    headers = headers,
                    clientName = "InnerTune",
                    moduleId = id,
                    transport = StreamTransportKind.DIRECT_AUDIO
                )
            }
        }

        throw IllegalStateException("YouTube refused all InnerTune audio candidates.")
    }

    private fun headersForStreamUrl(url: String): Map<String, String> {
        val clientParam = Regex("""[?&]c=([^&]+)""").find(url)?.groupValues?.getOrNull(1)?.uppercase()
        val ua = when (clientParam) {
            "ANDROID_MUSIC" -> com.zionhuang.innertube.models.YouTubeClient.ANDROID_MUSIC.userAgent
            "ANDROID" -> com.zionhuang.innertube.models.YouTubeClient.ANDROID.userAgent
            "TVHTML5" -> com.zionhuang.innertube.models.YouTubeClient.TVHTML5.userAgent
            else -> com.zionhuang.innertube.models.YouTubeClient.IOS.userAgent
        }
        return mapOf("User-Agent" to ua, "Accept" to "*/*")
    }
}
