package com.example.data.plugin

import com.example.audio.AudioQualityProfile
import com.example.data.pipepipe.PipePipeAudio
import com.example.data.pipepipe.PipePipeCallScope
import com.example.data.pipepipe.PipePipeStreamSource
import com.example.data.pipepipe.RawPipePipeAudio
import com.example.data.pipepipe.mapPipePipeAudio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class PipePipeResolverModuleTest {

    private class FakeSource(
        var streams: List<PipePipeAudio> = emptyList(),
        var failure: Exception? = null
    ) : PipePipeStreamSource {
        var calls = 0
        override fun warmUp() {}
        override fun audioStreams(videoId: String, scope: PipePipeCallScope?): List<PipePipeAudio> {
            calls++
            failure?.let { throw it }
            return streams
        }
    }

    private fun audio(
        itag: Int, url: String = "https://cdn.example/$itag", mime: String = "audio/webm; codecs=\"opus\"",
        bitrate: Int = 160_000, headers: Map<String, String> = emptyMap()
    ) = PipePipeAudio(itag, url, mime, bitrate, 48_000, 3_000_000L, 200_000L, headers)

    private fun module(source: PipePipeStreamSource, probe: (String, Map<String, String>) -> Boolean) =
        PipePipeResolverModule(probe, source)

    @Test fun extractionFailureSurfacesAsAnExceptionWithTheCause() = runBlocking {
        val boom = IOException("network down")
        val m = module(FakeSource(failure = boom)) { _, _ -> true }
        try {
            m.resolve("vid", AudioQualityProfile.HIGH)
            fail("expected an exception")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("PipePipe extraction failed"))
            assertTrue(e.message!!.contains("IOException"))
            // kotlinx.coroutines debug stack-trace recovery clones IllegalStateException across suspend boundaries.
            var root: Throwable? = e.cause
            while (root is IllegalStateException && root.message == e.message) {
                root = root.cause
            }
            assertEquals(boom, root)
        }
    }

    @Test fun emptyResultIsNullAndNeverProbes() = runBlocking {
        var probed = 0
        val m = module(FakeSource(streams = emptyList())) { _, _ -> probed++; true }
        assertNull(m.resolve("vid", AudioQualityProfile.HIGH))
        assertEquals(0, probed)
    }

    @Test fun bestCandidateIsProbedFirstAndServed() = runBlocking {
        val order = CopyOnWriteArrayList<String>()
        val src = FakeSource(streams = listOf(
            audio(140, mime = "audio/mp4; codecs=\"mp4a.40.2\"", bitrate = 128_000),
            audio(251, bitrate = 160_000)
        ))
        val resolved = module(src) { url, _ -> order.add(url); true }.resolve("vid", AudioQualityProfile.HIGH)
        assertNotNull(resolved)
        assertEquals(listOf("https://cdn.example/251"), order)
        assertEquals(251, resolved!!.candidate.itag)
        assertEquals("pipepipe_extractor", resolved.moduleId)
        assertEquals(StreamTransportKind.DIRECT_AUDIO, resolved.transport)
        assertEquals(resolved.playbackUri, resolved.mediaStreamUrl)
    }

    @Test fun codecInMimeDecidesBetweenCloseBitrates() = runBlocking {
        // Opus 120k (35 + 60) must beat AAC 130k (28 + 65) under HIGH, but only if the mapping keeps the codec.
        fun mapped(itag: Int, baseMime: String, codec: String?, br: Int) = mapPipePipeAudio(
            RawPipePipeAudio(itag, "https://cdn.example/$itag", true, true, baseMime, codec, br, br, 48_000, 1L, 1L, null)
        )!!
        val withCodec = listOf(mapped(251, "audio/webm", "opus", 120_000), mapped(140, "audio/mp4", "mp4a.40.2", 130_000))
        val first = AtomicReference<Int>()
        module(FakeSource(streams = withCodec)) { url, _ -> first.compareAndSet(null, url.substringAfterLast('/').toInt()); true }
            .resolve("vid", AudioQualityProfile.HIGH)
        assertEquals(251, first.get())
    }

    @Test fun failedProbeFallsBackToNextCandidate() = runBlocking {
        val probed = CopyOnWriteArrayList<String>()
        val src = FakeSource(streams = listOf(audio(251, bitrate = 160_000), audio(250, bitrate = 70_000), audio(249, bitrate = 50_000)))
        val resolved = module(src) { url, _ -> probed.add(url); probed.size >= 2 }.resolve("vid", AudioQualityProfile.HIGH)
        assertEquals(listOf("https://cdn.example/251", "https://cdn.example/250"), probed)
        assertEquals(250, resolved!!.candidate.itag)
    }

    @Test fun aProbeThatThrowsCountsAsFailedNotAsCrash() = runBlocking {
        var n = 0
        val src = FakeSource(streams = listOf(audio(251, bitrate = 160_000), audio(250, bitrate = 70_000)))
        val resolved = module(src) { _, _ -> if (n++ == 0) throw IOException("reset") else true }.resolve("vid", AudioQualityProfile.HIGH)
        assertEquals(250, resolved!!.candidate.itag)
    }

    @Test fun allProbesFailingThrowsAndStopsAtTheProbeLimit() = runBlocking {
        var probed = 0
        val src = FakeSource(streams = (1..5).map { audio(it, bitrate = 100_000 + it) })
        try {
            module(src) { _, _ -> probed++; false }.resolve("vid", AudioQualityProfile.HIGH)
            fail("expected an exception")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("refused all PipePipe audio candidates"))
        }
        assertEquals(2, probed) // MAX_PROBES: a dead CDN must not cost five round trips
    }

    @Test fun streamSpecificHeadersOverrideDefaultsCaseInsensitively() = runBlocking {
        val seen = AtomicReference<Map<String, String>>()
        val src = FakeSource(streams = listOf(audio(251, headers = mapOf("user-agent" to "Special/1.0", "X-Extra" to "1"))))
        val resolved = module(src) { _, h -> seen.set(h); true }.resolve("vid", AudioQualityProfile.HIGH)!!
        assertEquals(resolved.headers, seen.get())
        assertEquals("Special/1.0", resolved.headers.entries.single { it.key.equals("User-Agent", true) }.value)
        assertEquals(1, resolved.headers.keys.count { it.equals("User-Agent", true) })
        assertEquals("1", resolved.headers["X-Extra"])
        assertEquals("*/*", resolved.headers["Accept"])
    }

    @Test fun defaultHeadersAreSentWhenPipePipeSuppliesNone() = runBlocking {
        val resolved = module(FakeSource(streams = listOf(audio(251)))) { _, _ -> true }.resolve("vid", AudioQualityProfile.HIGH)!!
        assertTrue(resolved.headers["User-Agent"]!!.startsWith("Mozilla/5.0"))
    }

    @Test fun cancellingTheCallerAbortsTheBlockedExtraction() = runBlocking {
        val started = CountDownLatch(1)
        val observed = AtomicReference<PipePipeCallScope?>()
        val blocking = object : PipePipeStreamSource {
            override fun warmUp() {}
            override fun audioStreams(videoId: String, scope: PipePipeCallScope?): List<PipePipeAudio> {
                observed.set(scope)
                started.countDown()
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
                while (scope?.isCancelled != true) {
                    if (System.nanoTime() > deadline) throw AssertionError("extraction was never cancelled")
                    Thread.sleep(5)
                }
                throw IOException("Canceled")
            }
        }
        val job = launch(Dispatchers.Default) { module(blocking) { _, _ -> true }.resolve("vid", AudioQualityProfile.HIGH) }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        assertFalse(observed.get()!!.isCancelled)
        job.cancel()
        withTimeout(5_000) { job.join() }
        assertTrue(observed.get()!!.isCancelled)
    }
}
