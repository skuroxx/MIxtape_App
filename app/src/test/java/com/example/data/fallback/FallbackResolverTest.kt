package com.example.data.fallback

import com.example.data.music.potoken.BotGuardChallenge
import com.example.data.music.potoken.BotGuardTokenGenerator
import com.example.data.music.potoken.BotGuardVm
import com.example.data.music.potoken.ChallengeParser
import com.example.data.music.potoken.PotUrl
import com.example.security.Redactor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FallbackResolverTest {

    private fun cand(id: String, title: String, channel: String, dur: Int, views: Long = 1_000_000) =
        FallbackCandidate(id, title, channel, dur, views)

    private val pool = listOf(
        cand("mv", "The Weeknd - Blinding Lights (Official Music Video)", "TheWeekndVEVO", 262, 900_000_000),
        cand("live", "The Weeknd - Blinding Lights (Live at SNL)", "The Weeknd", 205, 5_000_000),
        cand("short", "Blinding Lights #shorts", "someone", 20, 100),
        cand("cover", "Blinding Lights - The Weeknd (Cover)", "randomguy", 201, 10_000),
        cand("topic", "Blinding Lights", "The Weeknd - Topic", 200, 400_000_000),
        cand("other", "Blinding Lights", "Some Other Band", 198, 1000),
        cand("karaoke", "Blinding Lights karaoke The Weeknd", "KaraokeHub", 200, 3_000_000)
    )

    @Test
    fun parser_readsVideoRenderers_andSkipsLiveStreams() {
        val json = """
        {"contents":{"twoColumnSearchResultsRenderer":{"primaryContents":{"sectionListRenderer":{"contents":[
          {"itemSectionRenderer":{"contents":[
            {"videoRenderer":{"videoId":"abc123","title":{"runs":[{"text":"Blinding Lights"}]},
              "ownerText":{"runs":[{"text":"The Weeknd - Topic"}]},
              "lengthText":{"simpleText":"3:20"},"viewCountText":{"simpleText":"1,234,567 views"},
              "ownerBadges":[{"metadataBadgeRenderer":{"style":"BADGE_STYLE_TYPE_VERIFIED_ARTIST"}}]}},
            {"videoRenderer":{"videoId":"live1","title":{"runs":[{"text":"24/7 radio"}]},
              "ownerText":{"runs":[{"text":"Radio"}]}}}
          ]}}]}}}}}
        """.trimIndent()
        val parsed = YouTubeSearchParser.parseVideos(json)
        assertEquals(1, parsed.size)
        with(parsed.first()) {
            assertEquals("abc123", videoId)
            assertEquals(200, durationSec)
            assertEquals(1_234_567L, viewCount)
            assertTrue(isVerifiedArtist)
        }
        assertTrue(YouTubeSearchParser.parseVideos("not json").isEmpty())
    }

    @Test
    fun ranker_prefersTopicAudio_andDropsClipsCoversAndWrongSongs() {
        val ranked = FallbackRanker.rank("Blinding Lights", "The Weeknd", 200, pool)
        assertEquals("topic", ranked.first().candidate.videoId)
        val ids = ranked.map { it.candidate.videoId }
        listOf("short", "cover", "karaoke", "other").forEach { assertTrue("$it should be dropped", it !in ids) }
    }

    @Test
    fun ranker_acceptsMvWhenItIsTheOnlyOption() {
        assertEquals(1, FallbackRanker.rank("Blinding Lights", "The Weeknd", 200, listOf(pool[0])).size)
    }

    @Test
    fun resolver_triesRankedCandidates_andCachesTheWinner() = runBlocking {
        var searches = 0
        val resolver = FallbackStreamResolver(searchVideos = { searches++; pool })
        val req = FallbackRequest("dead", "Blinding Lights", "The Weeknd", 200)
        val first = resolver.resolve(req) { id -> Result.success(id) }
        assertEquals("topic", first.getOrNull())
        assertEquals("topic", resolver.cachedSubstitute("dead"))
        resolver.resolve(req) { id -> Result.success(id) }
        assertEquals(1, searches)
    }

    @Test
    fun resolver_neverThrows_andReportsTrackUnavailable() = runBlocking {
        val offline = FallbackStreamResolver(searchVideos = { throw java.io.IOException("offline") })
        val r1 = offline.resolve(FallbackRequest("a", "T", "A", 100)) { Result.success(it) }
        assertTrue(r1.exceptionOrNull() is TrackUnavailableException)

        val dead = FallbackStreamResolver(searchVideos = { pool })
        val r2 = dead.resolve(FallbackRequest("b", "Blinding Lights", "The Weeknd", 200)) {
            Result.failure<String>(IllegalStateException("no stream"))
        }
        assertTrue(r2.exceptionOrNull() is TrackUnavailableException)
        assertNull(dead.cachedSubstitute("b"))
    }

    @Test
    fun resolver_dropsSubstituteThatFailedPlayback() = runBlocking {
        val resolver = FallbackStreamResolver(searchVideos = { pool })
        val req = FallbackRequest("dead", "Blinding Lights", "The Weeknd", 200)
        assertEquals("topic", resolver.resolve(req) { Result.success(it) }.getOrNull())
        assertEquals("topic", resolver.markSubstituteFailed("dead"))
        assertNull(resolver.cachedSubstitute("dead"))
        val next = resolver.resolve(req) { Result.success(it) }.getOrNull()
        assertTrue(next != null && next != "topic")
    }

    // ---- poToken: URL injection, session caching, 403 self-heal -------------------------------------------------

    private class FakeVm(var token: String = "SESSION_TOKEN_A") : BotGuardVm {
        var calls = 0
        override suspend fun mintSessionPoToken(
            challenge: BotGuardChallenge, interpreterJs: String, visitorData: String
        ): String? { calls++; return "${token}_$calls" }
    }

    private fun generator(vm: BotGuardVm?, now: () -> Long = { 0L }) = BotGuardTokenGenerator(
        context = null,
        httpClient = null,
        vm = vm,
        challengeFetcher = { v -> BotGuardChallenge("prog", null, "/*js*/", "trayride", v) },
        interpreterFetcher = { "/*js*/" },
        clock = now
    )

    @Test
    fun potUrl_appendsAndReplacesPot_andSkipsManifests() {
        val base = "https://rr1.googlevideo.com/videoplayback?itag=251&sig=abc"
        assertEquals("$base&pot=TOK", PotUrl.withPot(base, "TOK"))
        assertEquals("$base&pot=NEW", PotUrl.withPot("$base&pot=OLD", "NEW"))
        val hls = "https://manifest.googlevideo.com/api/manifest/hls_playlist/id/x.m3u8"
        assertEquals(hls, PotUrl.withPot(hls, "TOK"))
        assertEquals(base, PotUrl.withPot(base, ""))
    }

    @Test
    fun challengeParser_readsProgramInterpreterAndGlobalName() {
        val json = """{"responseContext":{"visitorData":"VD"},"bgChallenge":{"program":"P",
            "interpreterUrl":{"privateDoNotAccessOrElseTrustedResourceUrlWrappedValue":"//www.gstatic.com/x.js"},
            "globalName":"trayride"}}"""
        val c = ChallengeParser.parse(json)!!
        assertEquals("P", c.program)
        assertEquals("https://www.gstatic.com/x.js", c.interpreterUrl)
        assertEquals("trayride", c.globalName)
        assertEquals("VD", c.visitorData)
        assertNull(ChallengeParser.parse("{}"))
    }

    @Test
    fun sessionToken_isCachedSixHours_contentTokenPerVideo_andInvalidated() = runBlocking {
        var now = 0L
        val vm = FakeVm()
        val gen = generator(vm) { now }

        val a = gen.getPoTokenBundle("vid1", "VISITOR")!!
        val b = gen.getPoTokenBundle("vid2", "VISITOR")!!
        assertEquals(1, vm.calls)                              // WebView/VM only spun up once
        assertEquals(a.sessionPoToken, b.sessionPoToken)
        assertTrue(a.contentPoToken != b.contentPoToken)       // bound to (session, videoId)
        assertTrue(a.attested)

        now += 5 * 60 * 60_000L
        gen.getPoTokenBundle("vid1", "VISITOR")
        assertEquals(1, vm.calls)                              // still inside 6 h
        now += 61 * 60_000L
        gen.getPoTokenBundle("vid1", "VISITOR")
        assertEquals(2, vm.calls)                              // expired after 6 h

        gen.invalidateSession()
        val c = gen.getPoTokenBundle("vid1", "VISITOR")!!
        assertEquals(3, vm.calls)
        assertTrue(c.sessionPoToken.endsWith("_3"))
    }

    @Test
    fun noVm_returnsNullBundle_soNoFakePotIsEverAppended() = runBlocking {
        assertNull(generator(vm = null).getPoTokenBundle("vid", "VISITOR"))
    }

    @Test
    fun bundleToString_neverLeaksTokens() = runBlocking {
        val bundle = generator(FakeVm("SECRET")).getPoTokenBundle("vid", "VISITOR")!!
        assertTrue(!bundle.toString().contains("SECRET"))
        assertTrue(!bundle.toString().contains(bundle.contentPoToken))
    }

    @Test
    fun forbidden_invalidatesSession_andRetriesExactlyOnce() = runBlocking {
        var invalidations = 0
        val resolver = FallbackStreamResolver(searchVideos = { emptyList() }, onForbidden = { invalidations++ })
        var attempts = 0
        val result = resolver.withForbiddenRetry {
            attempts++
            if (attempts == 1) Result.failure<String>(HttpForbiddenException()) else Result.success("ok")
        }
        assertTrue(result.isSuccess)
        assertEquals(2, attempts)
        assertEquals(1, invalidations)

        // A second 403 is returned, not retried again.
        attempts = 0
        val failed = resolver.withForbiddenRetry<String> { attempts++; Result.failure(IllegalStateException("HTTP 403")) }
        assertTrue(failed.isFailure)
        assertEquals(2, attempts)

        // Non-403 failures never trigger a refresh.
        invalidations = 0
        resolver.withForbiddenRetry<String> { Result.failure(IllegalStateException("HTTP 404")) }
        assertEquals(0, invalidations)
    }

    @Test
    fun redactor_hidesPotAndVisitorHeaderInLogs() {
        val url = "https://rr1.googlevideo.com/videoplayback?itag=251&pot=SECRETPOT&sig=S"
        assertTrue(!Redactor.url(url).contains("SECRETPOT"))
        val text = Redactor.text("retry $url X-Goog-Visitor-Id: VISITORSECRET")
        assertTrue(!text.contains("SECRETPOT"))
        assertTrue(!text.contains("VISITORSECRET"))
    }
}
