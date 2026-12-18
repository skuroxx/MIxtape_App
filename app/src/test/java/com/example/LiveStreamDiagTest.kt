package com.example

import com.example.audio.AudioQualityProfile
import com.example.data.innertube.InnerTubeJsonParser
import com.example.data.music.InnerTubeMusicApi
import com.example.data.plugin.ModuleManager
import com.example.data.plugin.ModulePlaybackResolver
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.models.YouTubeClient
import com.metrolist.innertubex.models.response.PlayerResponse
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.compression.ContentEncoding
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.statement.bodyAsText
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import org.junit.Test

class LiveStreamDiagTest {

    @Test
    fun diagnoseLiveStreams() = runBlocking {
        val http = HttpClient(CIO) {
            expectSuccess = false
            followRedirects = true
            install(ContentNegotiation) { json(InnerTubeJsonParser.json) }
            install(ContentEncoding) { gzip(); deflate() }
        }
        val it = InnerTube(httpClient = http)
        val cipher = YouTubeCipherService(httpClient = http)
        val cfg = YtConfigParserImpl(httpClient = http, innerTube = it, cipherService = cipher)
        val extractorNoToken = InnerTubeExtractor(
            configParser = cfg,
            cipherService = cipher,
            innerTube = it
        )

        // 1. Check what Quick Picks returns
        val searchResp = it.search(
            client = YouTubeClient.WEB_REMIX,
            query = "top hits official audio 2025",
            params = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D",
            continuation = null,
            setLogin = false
        ).bodyAsText()
        val songs = InnerTubeJsonParser.parseSearchResults(searchResp).songs
        println("DIAG_SEARCH_COUNT=${songs.size}")
        songs.take(5).forEach { s ->
            println("DIAG_SONG: id=${s.videoId} title=${s.title} artist=${s.artist}")
        }

        val testIds = (songs.take(3).map { it.videoId } + listOf("dQw4w9WgXcQ", "4NRXx6U8ABQ")).distinct()
        for (vid in testIds) {
            val resNoTok = runCatching {
                extractorNoToken.extract(
                    videoId = vid,
                    hints = ContentHints(wantVideo = false),
                    excludedClients = emptySet(),
                    audioQuality = AudioQuality.HIGH
                )
            }
            println("DIAG_EXTRACTOR_NOTOK[$vid] = ${resNoTok.getOrNull()?.let { "OK client=${it.clientName} itag=${it.itag} url=${it.audioUrl.take(60)}" } ?: "ERR=${resNoTok.exceptionOrNull()?.message}"}")
        }

        // Also test every YouTubeClient companion constant
        val allClients = listOf(
            YouTubeClient.ANDROID_VR_NO_AUTH,
            YouTubeClient.ANDROID_VR_1_65_10,
            YouTubeClient.ANDROID_VR_1_43_32,
            YouTubeClient.VISIONOS_0_1,
            YouTubeClient.IOS,
            YouTubeClient.TVHTML5,
            YouTubeClient.TVHTML5_SIMPLY,
            YouTubeClient.WEB_REMIX,
            YouTubeClient.WEB,
            YouTubeClient.MWEB,
            YouTubeClient.WEB_CREATOR,
            YouTubeClient.ANDROID_MUSIC
        )
        val sampleVid = testIds.first()
        for (c in allClients) {
            val r = runCatching {
                val p = it.player(c, sampleVid, null, null, null, null, null).bodyAsText()
                val pr = InnerTubeJsonParser.json.decodeFromString(PlayerResponse.serializer(), p)
                val status = pr.playabilityStatus.status
                val reason = pr.playabilityStatus.reason
                val fmtCount = pr.streamingData?.adaptiveFormats?.size ?: 0
                val hls = pr.streamingData?.hlsManifestUrl != null
                "status=$status fmt=$fmtCount hls=$hls reason=$reason"
            }
            println("DIAG_CLIENT[$sampleVid][${c.clientName}] = ${r.getOrElse { "EX=${it.message}" }}")
        }
    }
}
