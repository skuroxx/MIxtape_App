package com.example.data.plugin

import com.example.audio.AudioQualityProfile
import com.example.audio.StreamFormatCandidate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ModulePlaybackResolverTest {

    private fun fakeSource(id: String) = ResolvedPlaybackSource(
        playbackUri = "https://cdn.example.com/$id",
        mediaStreamUrl = "https://cdn.example.com/$id",
        candidate = StreamFormatCandidate("https://cdn.example.com/$id", 251, "audio/webm", 160_000, 48_000, null, 1_000L, 180_000L),
        headers = mapOf("User-Agent" to "MixtapeTest"),
        clientName = "Test",
        moduleId = "test_mod",
        transport = StreamTransportKind.DIRECT_AUDIO
    )

    @Test fun concurrentCallsCoalesceIntoSingleModuleResolve() = runBlocking {
        val hits = AtomicInteger(0)
        val module = object : PlaybackResolverModule {
            override val id = "test_mod"
            override val displayName = "Test"
            override val priority = 1
            override suspend fun resolve(videoId: String, profile: AudioQualityProfile): ResolvedPlaybackSource {
                hits.incrementAndGet()
                delay(120L)
                return fakeSource(videoId)
            }
        }
        val manager = ModuleManager(api = null, initialModules = listOf(module))
        val resolver = ModulePlaybackResolver(manager)

        val results = (1..6).map {
            async(Dispatchers.Default) {
                resolver.resolvePlaybackStream("vid_shared", AudioQualityProfile.HIGH)
            }
        }.awaitAll()

        assertTrue(results.all { it.isSuccess })
        assertEquals(1, hits.get())
    }

    @Test fun cancellingResolveDoesNotDegradeModuleHealthOrHangNextCaller() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val hits = AtomicInteger(0)
        val module = object : PlaybackResolverModule {
            override val id = "test_mod"
            override val displayName = "Test"
            override val priority = 1
            override suspend fun resolve(videoId: String, profile: AudioQualityProfile): ResolvedPlaybackSource {
                val n = hits.incrementAndGet()
                if (n == 1) {
                    started.complete(Unit)
                    delay(5_000L)
                }
                return fakeSource(videoId)
            }
        }
        val manager = ModuleManager(api = null, initialModules = listOf(module))
        val resolver = ModulePlaybackResolver(manager)

        val job = async(Dispatchers.Default) {
            resolver.resolvePlaybackStream("vid_cancel", AudioQualityProfile.HIGH)
        }
        started.await()
        job.cancelAndJoin()

        val statusAfterCancel = manager.moduleHealth.value.first()
        assertEquals(0, statusAfterCancel.failureCount)
        assertEquals(0, statusAfterCancel.consecutiveFailures)

        val next = withTimeout(2_000L) {
            resolver.resolvePlaybackStream("vid_cancel", AudioQualityProfile.HIGH)
        }
        assertTrue(next.isSuccess)
    }

    @Test fun streamCacheEvictsOldEntriesBeyondCap() = runBlocking {
        val hits = AtomicInteger(0)
        val module = object : PlaybackResolverModule {
            override val id = "test_mod"
            override val displayName = "Test"
            override val priority = 1
            override suspend fun resolve(videoId: String, profile: AudioQualityProfile): ResolvedPlaybackSource {
                hits.incrementAndGet()
                return fakeSource(videoId)
            }
        }
        val resolver = ModulePlaybackResolver(ModuleManager(api = null, initialModules = listOf(module)))
        for (i in 1..60) {
            resolver.resolvePlaybackStream("vid_$i", AudioQualityProfile.HIGH)
            // Ensure distinct resolvedAtMs timestamps if needed on fast CPUs
            if (i == 1) delay(2L)
        }
        assertEquals(60, hits.get())
        // Wait briefly and resolve vid_60 (newest -> cache hit) vs vid_1 (oldest -> evicted)
        resolver.resolvePlaybackStream("vid_60", AudioQualityProfile.HIGH)
        assertEquals(60, hits.get())
        resolver.resolvePlaybackStream("vid_1", AudioQualityProfile.HIGH)
        assertEquals(61, hits.get())
    }

    // ---- network invalidation must also cover resolves that are still in flight ---------------------------------

    private fun gatedModule(
        hits: AtomicInteger,
        started: CompletableDeferred<Unit>,
        gate: CompletableDeferred<Unit>
    ) = object : PlaybackResolverModule {
        override val id = "test_mod"
        override val displayName = "Test"
        override val priority = 1
        override suspend fun resolve(videoId: String, profile: AudioQualityProfile): ResolvedPlaybackSource {
            val n = hits.incrementAndGet()
            if (n == 1) {
                // The first resolve is "on the old network": it hangs until the test releases it.
                started.complete(Unit)
                gate.await()
            }
            return fakeSource("${videoId}_$n")
        }
    }

    @Test fun invalidateAllDetachesInFlightResolveSoLaterCallsNeverJoinIt() = runBlocking {
        val hits = AtomicInteger(0)
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val resolver = ModulePlaybackResolver(
            ModuleManager(api = null, initialModules = listOf(gatedModule(hits, started, gate)))
        )

        val old = async(Dispatchers.Default) { resolver.resolvePlaybackStream("vid_net", AudioQualityProfile.HIGH) }
        started.await()

        // Wi-Fi -> mobile data while the first resolve is still running. Nothing is cached yet, so only the in-flight
        // key exists: it must still be invalidated.
        resolver.invalidateAll()

        val fresh = withTimeout(2_000L) { resolver.resolvePlaybackStream("vid_net", AudioQualityProfile.HIGH) }
        assertTrue("a post-switch call must not join the pre-switch resolve", fresh.getOrThrow().url.endsWith("vid_net_2"))
        assertEquals(2, hits.get())

        gate.complete(Unit)
        val oldResult = withTimeout(2_000L) { old.await() }
        // The pre-switch resolve finishes late: its URL must neither be handed out nor cached.
        assertTrue(oldResult.getOrThrow().url.endsWith("vid_net_2"))
        assertEquals(2, hits.get())
        val again = resolver.resolvePlaybackStream("vid_net", AudioQualityProfile.HIGH)
        assertTrue(again.getOrThrow().url.endsWith("vid_net_2"))
        assertEquals(2, hits.get())
    }

    @Test fun invalidateByVideoIdDetachesInFlightResolveToo() = runBlocking {
        val hits = AtomicInteger(0)
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val resolver = ModulePlaybackResolver(
            ModuleManager(api = null, initialModules = listOf(gatedModule(hits, started, gate)))
        )

        val old = async(Dispatchers.Default) { resolver.resolvePlaybackStream("vid_one", AudioQualityProfile.HIGH) }
        started.await()
        resolver.invalidate("vid_one")

        val fresh = withTimeout(2_000L) { resolver.resolvePlaybackStream("vid_one", AudioQualityProfile.HIGH) }
        assertTrue(fresh.getOrThrow().url.endsWith("vid_one_2"))
        gate.complete(Unit)
        assertTrue(withTimeout(2_000L) { old.await() }.getOrThrow().url.endsWith("vid_one_2"))
        assertEquals(2, hits.get())
    }

    @Test fun callerThatJoinedAnInFlightResolveDiscardsItWhenTheNetworkChanges() = runBlocking {
        val hits = AtomicInteger(0)
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val resolver = ModulePlaybackResolver(
            ModuleManager(api = null, initialModules = listOf(gatedModule(hits, started, gate)))
        )

        val first = async(Dispatchers.Default) { resolver.resolvePlaybackStream("vid_join", AudioQualityProfile.HIGH) }
        started.await()
        val joiner = async(Dispatchers.Default) { resolver.resolvePlaybackStream("vid_join", AudioQualityProfile.HIGH) }
        delay(150L) // let the second caller attach to the first caller's resolve

        resolver.invalidateAll()
        gate.complete(Unit)

        val r1 = withTimeout(3_000L) { first.await() }
        val r2 = withTimeout(3_000L) { joiner.await() }
        assertTrue("originator must not return the pre-switch URL", r1.getOrThrow().url.endsWith("vid_join_2"))
        assertTrue("joiner must not return the pre-switch URL", r2.getOrThrow().url.endsWith("vid_join_2"))
        assertEquals(2, hits.get())
    }

    @Test fun failureFromAResolveInvalidatedMidFlightIsNotReturnedToTheCaller() = runBlocking {
        val hits = AtomicInteger(0)
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val module = object : PlaybackResolverModule {
            override val id = "test_mod"
            override val displayName = "Test"
            override val priority = 1
            override suspend fun resolve(videoId: String, profile: AudioQualityProfile): ResolvedPlaybackSource {
                val n = hits.incrementAndGet()
                if (n == 1) {
                    started.complete(Unit)
                    gate.await()
                    // The old network is gone: this resolve dies with a network error.
                    throw java.io.IOException("old network down")
                }
                return fakeSource("${videoId}_$n")
            }
        }
        val resolver = ModulePlaybackResolver(ModuleManager(api = null, initialModules = listOf(module)))

        val old = async(Dispatchers.Default) { resolver.resolvePlaybackStream("vid_fail", AudioQualityProfile.HIGH) }
        started.await()
        resolver.invalidateAll()
        gate.complete(Unit)

        val result = withTimeout(3_000L) { old.await() }
        assertTrue("a failure from the invalidated resolve must not be the answer", result.isSuccess)
        assertTrue(result.getOrThrow().url.endsWith("vid_fail_2"))
    }

    @Test fun generationRegistryStaysBoundedAndInvalidationStillWorksAfterPruning() = runBlocking {
        val hits = AtomicInteger(0)
        val module = object : PlaybackResolverModule {
            override val id = "test_mod"
            override val displayName = "Test"
            override val priority = 1
            override suspend fun resolve(videoId: String, profile: AudioQualityProfile): ResolvedPlaybackSource {
                hits.incrementAndGet()
                return fakeSource(videoId)
            }
        }
        val resolver = ModulePlaybackResolver(ModuleManager(api = null, initialModules = listOf(module)))
        for (i in 1..900) resolver.resolvePlaybackStream("many_$i", AudioQualityProfile.HIGH)
        assertTrue("registry must be bounded, was ${resolver.generationRegistrySizeForTest()}", resolver.generationRegistrySizeForTest() <= 520)

        // A key that was pruned long ago still resolves, and invalidating it still forces a fresh resolve.
        val before = hits.get()
        resolver.resolvePlaybackStream("many_1", AudioQualityProfile.HIGH)
        assertEquals(before + 1, hits.get())
        resolver.invalidate("many_1")
        resolver.resolvePlaybackStream("many_1", AudioQualityProfile.HIGH)
        assertEquals(before + 2, hits.get())
    }
}
