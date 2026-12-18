package com.example.player

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PlaybackDiagnosticsTest {

    @Test
    fun resolveAverageAndMax() {
        PlaybackDiagnostics.reset()
        PlaybackDiagnostics.recordResolve(100)
        PlaybackDiagnostics.recordResolve(300)
        val s = PlaybackDiagnostics.snapshot()
        assertEquals(2, s.resolveCount)
        assertEquals(200L, s.resolveAvgMs)
        assertEquals(300L, s.resolveMaxMs)
    }

    @Test
    fun prefetchSuccessRateHandlesZeroStarts() {
        PlaybackDiagnostics.reset()
        assertEquals(0f, PlaybackDiagnostics.snapshot().prefetchSuccessRate, 0f)
        PlaybackDiagnostics.recordPrefetchStarted()
        PlaybackDiagnostics.recordPrefetchStarted()
        PlaybackDiagnostics.recordPrefetchReady()
        assertEquals(0.5f, PlaybackDiagnostics.snapshot().prefetchSuccessRate, 0.0001f)
    }

    @Test
    fun resetClearsEverything() {
        PlaybackDiagnostics.recordUnderrun()
        PlaybackDiagnostics.recordRebuffer()
        PlaybackDiagnostics.reset()
        val s = PlaybackDiagnostics.snapshot()
        assertEquals(0, s.underruns)
        assertEquals(0, s.rebuffers)
    }

    @Test
    fun runCatchingCancellableRethrowsCancellation() {
        try {
            runCatchingCancellable { throw CancellationException("stop") }
            fail("cancellation must propagate")
        } catch (e: CancellationException) {
            assertEquals("stop", e.message)
        }
    }

    @Test
    fun runCatchingCancellableCapturesOtherFailures() {
        val r = runCatchingCancellable { error("boom") }
        assertTrue(r.isFailure)
        assertEquals("boom", r.exceptionOrNull()?.message)
        assertEquals(7, runCatchingCancellable { 7 }.getOrNull())
    }

    @Test
    fun cacheReadOutcomesAreCountedSeparatelyWithTheirOwnBytes() {
        PlaybackDiagnostics.reset()
        PlaybackDiagnostics.recordCacheRead(cachedBytes = 1_000L, upstreamBytes = 0L)   // full cache hit
        PlaybackDiagnostics.recordCacheRead(cachedBytes = 600L, upstreamBytes = 400L)   // mixed read
        PlaybackDiagnostics.recordCacheRead(cachedBytes = 0L, upstreamBytes = 500L)     // upstream-only miss
        PlaybackDiagnostics.recordCacheRead(cachedBytes = 0L, upstreamBytes = 0L)       // moved nothing: not a lookup
        val s = PlaybackDiagnostics.snapshot()
        assertEquals(1, s.cacheFullHits)
        assertEquals(1, s.cacheMixedReads)
        assertEquals(1, s.cacheMisses)
        assertEquals(3, s.cacheLookups)
        assertEquals(2, s.cacheHits)
        assertEquals(1_600L, s.cacheBytesRead)
        assertEquals(900L, s.networkBytesDownloaded)
        assertEquals(1f / 3f, s.cacheFullHitRate, 0.0001f)
        assertEquals(2f / 3f, s.cacheHitRate, 0.0001f)
        assertEquals(1_600f / 2_500f, s.cacheByteHitRate, 0.0001f)
    }

    @Test
    fun cacheIgnoredIsNeitherAHitNorAMiss() {
        PlaybackDiagnostics.reset()
        PlaybackDiagnostics.recordCacheIgnored()
        val s = PlaybackDiagnostics.snapshot()
        assertEquals(1, s.cacheIgnored)
        assertEquals(0, s.cacheLookups)
        assertEquals(0f, s.cacheHitRate, 0f)
    }

    @Test
    fun manifestOnlyPrefetchIsNotCountedAsReady() {
        PlaybackDiagnostics.reset()
        PlaybackDiagnostics.recordPrefetchStarted()
        PlaybackDiagnostics.recordPrefetchStarted()
        PlaybackDiagnostics.recordPrefetchReady()
        PlaybackDiagnostics.recordPrefetchManifestOnly()
        val s = PlaybackDiagnostics.snapshot()
        assertEquals(1, s.prefetchReady)
        assertEquals(1, s.prefetchManifestOnly)
        assertEquals(0.5f, s.prefetchSuccessRate, 0.0001f)
    }

    @Test
    fun cacheLookupTimingAveragesRecordedLookups() {
        PlaybackDiagnostics.reset()
        PlaybackDiagnostics.recordCacheLookupUs(100L)
        PlaybackDiagnostics.recordCacheLookupUs(300L)
        assertEquals(200L, PlaybackDiagnostics.snapshot().cacheLookupAvgUs)
    }

    @Test
    fun v74ReuseVersusPrepareAndRecoveryCounters() {
        PlaybackDiagnostics.reset()
        PlaybackDiagnostics.recordStreamReused("loaded_item")
        PlaybackDiagnostics.recordStreamReused("disk_cache")
        PlaybackDiagnostics.recordStreamPrepared("resolved")
        PlaybackDiagnostics.recordCacheError()
        PlaybackDiagnostics.recordBufferingStart()
        PlaybackDiagnostics.recordBufferingEnd(120)
        PlaybackDiagnostics.recordNetworkRecovery("network_changed")
        val s = PlaybackDiagnostics.snapshot()
        assertEquals(2, s.streamReused)
        assertEquals(1, s.streamPrepared)
        assertEquals(1, s.cacheErrors)
        assertEquals(1, s.bufferingStarts)
        assertEquals(1, s.networkRecoveries)
        val log = PlaybackDiagnostics.lifecycleEvents().joinToString("\n")
        assertTrue(log.contains("stream_reused loaded_item"))
        assertTrue(log.contains("buffering_end 120ms"))
        PlaybackDiagnostics.reset()
        assertEquals(0, PlaybackDiagnostics.snapshot().streamReused)
    }

    @Test
    fun liveStateComesFromProvidersAndSurvivesTheirFailure() {
        PlaybackDiagnostics.liveProvider = { PlaybackDiagnostics.Live(bufferedDurationMs = 9_000L, activeDeck = "state=3") }
        PlaybackDiagnostics.cachedBytesProbe = { 4_096L }
        val live = PlaybackDiagnostics.live()
        assertEquals(9_000L, live.bufferedDurationMs)
        assertEquals(4_096L, live.cachedBytes)
        PlaybackDiagnostics.liveProvider = { error("service gone") }
        PlaybackDiagnostics.cachedBytesProbe = null
        assertEquals(0L, PlaybackDiagnostics.live().bufferedDurationMs)
        PlaybackDiagnostics.liveProvider = null
    }
}
