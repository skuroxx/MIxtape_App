package com.example

import com.example.audio.AudioFormatSelector
import com.example.audio.AudioQualityProfile
import com.example.audio.StreamFormatCandidate
import com.example.audio.TrackMetadataFormatter
import com.example.data.innertube.InnerTubeJsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioAndParserUnitTest {

    @Test
    fun audioFormatSelector_picksHighestOpusForHighQuality() {
        val candidates = listOf(
            StreamFormatCandidate("https://stream/low", 249, "audio/webm; codecs=\"opus\"", 55_000, 48_000, -5.0, 1_000_000L, 180_000L),
            StreamFormatCandidate("https://stream/aac", 140, "audio/mp4; codecs=\"mp4a.40.2\"", 128_000, 44_100, -5.0, 2_500_000L, 180_000L),
            StreamFormatCandidate("https://stream/high", 251, "audio/webm; codecs=\"opus\"", 160_000, 48_000, -5.0, 3_200_000L, 180_000L)
        )

        val selected = AudioFormatSelector.selectBestStream(candidates, AudioQualityProfile.HIGH)
        assertNotNull(selected)
        assertEquals(251, selected!!.itag)
        assertEquals("OPUS • 160 kbps • 48 kHz", selected.technicalBadge)
    }

    @Test
    fun audioFormatSelector_picksLowBitrateForDataSaver() {
        val candidates = listOf(
            StreamFormatCandidate("https://stream/low", 249, "audio/webm; codecs=\"opus\"", 58_000, 48_000, null, 1_000_000L, 180_000L),
            StreamFormatCandidate("https://stream/high", 251, "audio/webm; codecs=\"opus\"", 256_000, 48_000, null, 4_000_000L, 180_000L)
        )

        val selected = AudioFormatSelector.selectBestStream(candidates, AudioQualityProfile.DATA_SAVER)
        assertNotNull(selected)
        assertEquals(249, selected!!.itag)
    }

    @Test
    fun trackMetadataFormatter_formatsDurationAndUpscalesArtwork() {
        assertEquals("3:45", TrackMetadataFormatter.formatDurationSeconds(225))
        assertEquals("1:02:05", TrackMetadataFormatter.formatDurationSeconds(3725))
        val upscaled = TrackMetadataFormatter.upscaleArtworkUrl(
            "https://lh3.googleusercontent.com/abc=w120-h120-l90-rj",
            544
        )
        assertTrue(upscaled.contains("=w544-h544-l90-rj"))
    }

    @Test
    fun innerTubeJsonParser_parsesSearchSuggestions() {
        val sampleJson = """
            {
              "contents": [{
                "searchSuggestionsSectionRenderer": {
                  "contents": [{
                    "searchSuggestionRenderer": {
                      "suggestion": { "runs": [{"text": "daft punk instant crush"}] },
                      "navigationEndpoint": { "searchEndpoint": { "query": "daft punk instant crush" } }
                    }
                  }]
                }
              }]
            }
        """.trimIndent()

        val suggestions = InnerTubeJsonParser.parseSearchSuggestions(sampleJson)
        assertEquals(listOf("daft punk instant crush"), suggestions)
    }

    @Test
    fun dashDescriptorProcessor_buildsValidEscapedMpdAndRegisters() {
        val mpd = com.example.data.plugin.DashDescriptorProcessor.buildSyntheticAudioMpd(
            com.example.data.plugin.DashDescriptorProcessor.DashAudioTrackSpec(
                id = "vid123_251",
                url = "https://rr1.googlevideo.com/videoplayback?itag=251&pot=abc&mime=audio/webm",
                mimeType = "audio/webm; codecs=\"opus\"",
                codecs = "opus",
                bitrate = 160_000,
                sampleRate = 48_000,
                initRange = com.example.data.plugin.ByteRangeSpec(0L, 267L),
                indexRange = com.example.data.plugin.ByteRangeSpec(268L, 840L),
                durationMs = 212_500L
            )
        )

        assertTrue(mpd.contains("""mediaPresentationDuration="PT212.500S""""))
        assertTrue(mpd.contains("""mimeType="audio/webm""""))
        assertTrue(mpd.contains("""codecs="opus""""))
        assertTrue(mpd.contains("""indexRange="268-840""""))
        assertTrue(mpd.contains("""<Initialization range="0-267"/>"""))
        assertTrue(mpd.contains("itag=251&amp;pot=abc&amp;mime=audio/webm"))

        val uri = com.example.player.DashManifestRegistry.register("vid123_251", mpd)
        assertEquals("pulse-dash://vid123_251", uri)
        val stored = com.example.player.DashManifestRegistry.getBytes(uri)
        assertNotNull(stored)
        assertEquals(mpd, String(stored!!, Charsets.UTF_8))
    }

    @Test
    fun moduleManager_routesByPriorityAndFallsBackWithHealthTracking() = kotlinx.coroutines.test.runTest {
        val expectedCandidate = StreamFormatCandidate(
            "https://stream/ok",
            251,
            "audio/webm; codecs=\"opus\"",
            160_000,
            48_000,
            -4.5,
            3_000_000L,
            200_000L
        )
        val failingPrimary = object : com.example.data.plugin.PlaybackResolverModule {
            override val id = "primary_fail"
            override val displayName = "Primary"
            override val priority = 1
            override suspend fun resolve(
                videoId: String,
                profile: AudioQualityProfile
            ): com.example.data.plugin.ResolvedPlaybackSource? {
                throw IllegalStateException("403 forbidden")
            }
        }
        val healthyFallback = object : com.example.data.plugin.PlaybackResolverModule {
            override val id = "fallback_ok"
            override val displayName = "Fallback"
            override val priority = 2
            override suspend fun resolve(
                videoId: String,
                profile: AudioQualityProfile
            ): com.example.data.plugin.ResolvedPlaybackSource {
                return com.example.data.plugin.ResolvedPlaybackSource(
                    playbackUri = expectedCandidate.url,
                    mediaStreamUrl = expectedCandidate.url,
                    candidate = expectedCandidate,
                    clientName = "TestClient",
                    moduleId = id,
                    transport = com.example.data.plugin.StreamTransportKind.DIRECT_AUDIO
                )
            }
        }

        val manager = com.example.data.plugin.ModuleManager(
            api = null,
            initialModules = listOf(healthyFallback, failingPrimary),
            streamProber = { _, _ -> true }
        )

        val result = manager.resolveAcrossModules("vid123", AudioQualityProfile.HIGH)
        assertTrue(result.isSuccess)
        assertEquals("fallback_ok", result.getOrThrow().moduleId)

        val health = manager.moduleHealth.value.associateBy { it.moduleId }
        assertEquals(1, health["primary_fail"]?.failureCount)
        assertEquals(1, health["fallback_ok"]?.successCount)
    }

    @Test
    fun innerTubeMusicApi_buildsPlaybackHeadersAndRegistryResolvesSegments() {
        val headers = com.example.data.music.InnerTubeMusicApi.buildPlaybackHeadersForClient(
            client = com.metrolist.innertubex.models.YouTubeClient.WEB_REMIX,
            visitorData = "CgtTestVisitor123"
        )
        assertEquals("https://music.youtube.com", headers["Origin"])
        assertEquals("https://music.youtube.com/", headers["Referer"])
        assertEquals("CgtTestVisitor123", headers["X-Goog-Visitor-Id"])
        assertTrue(!headers["User-Agent"].isNullOrBlank())

        com.example.player.StreamHeaderRegistry.clear()
        val manifestUrl = "https://rr1---sn-abc.googlevideo.com/videoplayback?id=o-ABC123&itag=251"
        com.example.player.StreamHeaderRegistry.register(manifestUrl, headers)

        // Exact match
        assertEquals("CgtTestVisitor123", com.example.player.StreamHeaderRegistry.getHeaders(manifestUrl)["X-Goog-Visitor-Id"])
        // Redirected / segment URL sharing id or googlevideo host inherits playback headers
        val segmentUrl = "https://rr5---sn-xyz.googlevideo.com/videoplayback?id=o-ABC123&range=0-65535"
        assertEquals("https://music.youtube.com", com.example.player.StreamHeaderRegistry.getHeaders(segmentUrl)["Origin"])
    }

    @Test
    fun botGuardTokenGenerator_mintsUrlSafeCachedTokensAndInvalidates() = kotlinx.coroutines.test.runTest {
        val generator = com.example.data.music.potoken.BotGuardTokenGenerator(
            context = null,
            httpClient = null
        )
        assertEquals(false, generator.capabilities.usesWebView)

        val tokenA = generator.getPoToken(videoId = "dQw4w9WgXcQ", visitorData = "CgtVisitor001", sessionId = null)
        assertTrue(tokenA.playerRequestToken.isNotBlank())
        assertTrue(tokenA.streamingDataToken.isNotBlank())
        assertTrue(!tokenA.playerRequestToken.contains("+"))
        assertTrue(!tokenA.playerRequestToken.contains("/"))
        assertTrue(!tokenA.playerRequestToken.contains("="))
        assertTrue(tokenA.playerRequestToken != tokenA.streamingDataToken)

        // Cached hit returns identical tokens
        val tokenACached = generator.getPoToken(videoId = "dQw4w9WgXcQ", visitorData = "CgtVisitor001", sessionId = null)
        assertEquals(tokenA.playerRequestToken, tokenACached.playerRequestToken)
        assertEquals(tokenA.streamingDataToken, tokenACached.streamingDataToken)

        // Pre-minted integrity tokens override cold-start synthesis and clear on invalidation
        generator.setPreMintedTokens("minted_player_tok", "minted_gvs_tok", "CgtVisitor001")
        val manual = generator.getPoToken(videoId = "dQw4w9WgXcQ", visitorData = "CgtVisitor001", sessionId = null)
        assertEquals("minted_player_tok", manual.playerRequestToken)
        assertEquals("minted_gvs_tok", manual.streamingDataToken)

        generator.invalidateAttestation()
        val afterInvalidate = generator.getPoToken(videoId = "dQw4w9WgXcQ", visitorData = "CgtVisitor001", sessionId = null)
        assertTrue(afterInvalidate.playerRequestToken != "minted_player_tok")
    }

    @Test
    fun streamHints_onlyAllowTransportsMedia3CanPlay() {
        val hints = com.example.data.music.InnerTubeMusicApi.STREAM_HINTS
        // SABR would make InnerTubeX hand back `sabr://<id>`, which ExoPlayer cannot open.
        assertEquals(false, hints.allowSabr)
        assertEquals(true, hints.allowHls)
        assertEquals(true, hints.allowBoundedRange)
        // Tokenless IOS_PRODUCER (itag 18) is the only token-free path in InnerTubeX v0.12.0.
        assertEquals(true, hints.allowProgressive)
        assertEquals(false, hints.wantVideo)
    }

    @Test
    fun seekPrecisionHelpers_preserveExactPositionsWithoutRoundingDrift() {
        val threeMinutesMs = 180_000L
        val targetTwoFiftyMs = 170_000L
        val fraction = com.example.ui.components.computeSeekFraction(targetTwoFiftyMs, threeMinutesMs)
        val restored = com.example.ui.components.computeSeekTargetMs(fraction, threeMinutesMs)
        assertEquals(targetTwoFiftyMs, restored)
        assertEquals("2:50", TrackMetadataFormatter.formatDurationMs(restored))
        assertEquals(0L, com.example.ui.components.computeSeekTargetMs(0.5f, 0L))
        assertEquals(0f, com.example.ui.components.computeSeekFraction(5_000L, 0L), 0.0001f)
    }
}
