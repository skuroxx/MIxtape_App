package com.example.data.plugin

import com.example.audio.AudioQualityProfile
import com.example.audio.StreamFormatCandidate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** InnerTubeX must stay the primary resolver; PipePipe is only ever the fallback behind it. */
class PrimaryModuleOrderTest {

    private class FakeModule(
        override val id: String,
        override val priority: Int,
        private val log: MutableList<String>,
        @Volatile var failing: Boolean = false
    ) : PlaybackResolverModule {
        override val displayName: String = id
        override suspend fun resolve(videoId: String, profile: AudioQualityProfile): ResolvedPlaybackSource {
            log.add(id)
            if (failing) throw IllegalStateException("403 forbidden")
            val url = "https://cdn.example/$id/$videoId"
            return ResolvedPlaybackSource(
                playbackUri = url,
                mediaStreamUrl = url,
                candidate = StreamFormatCandidate(url, 251, "audio/webm", 160_000, 48_000, null, 1_000L, 180_000L),
                clientName = id,
                moduleId = id,
                transport = StreamTransportKind.DIRECT_AUDIO
            )
        }
    }

    private fun manager(vararg modules: PlaybackResolverModule) =
        ModuleManager(api = null, initialModules = modules.toList(), streamProber = { _, _ -> true })

    @Test fun pipePipeIsNeverCalledWhileInnerTubeXWorks() = runBlocking {
        val log = CopyOnWriteArrayList<String>()
        val primary = FakeModule("metrolist_innertubex", 1, log)
        val fallback = FakeModule("pipepipe_extractor", 5, log)
        val m = manager(fallback, primary)
        repeat(5) { i ->
            assertEquals("metrolist_innertubex", m.resolveAcrossModules("song$i", AudioQualityProfile.HIGH).getOrThrow().moduleId)
        }
        assertTrue(log.none { it == "pipepipe_extractor" })
    }

    @Test fun innerTubeXIsStillTriedFirstAfterRepeatedFailures() = runBlocking {
        val log = CopyOnWriteArrayList<String>()
        val primary = FakeModule("metrolist_innertubex", 1, log, failing = true)
        val fallback = FakeModule("pipepipe_extractor", 5, log)
        val m = manager(primary, fallback)

        // Three consecutive primary failures (enough to degrade any other module) are rescued by the fallback.
        repeat(3) { i ->
            assertEquals("pipepipe_extractor", m.resolveAcrossModules("down$i", AudioQualityProfile.HIGH).getOrThrow().moduleId)
        }
        assertEquals(3, m.moduleHealth.value.first { it.moduleId == "metrolist_innertubex" }.consecutiveFailures)

        // InnerTubeX recovers: it must be first in line again, and win, so its failure streak can reset.
        primary.failing = false
        log.clear()
        val result = m.resolveAcrossModules("recovered", AudioQualityProfile.HIGH).getOrThrow()
        assertEquals("metrolist_innertubex", result.moduleId)
        assertEquals(listOf("metrolist_innertubex"), log.toList())
        assertEquals(0, m.moduleHealth.value.first { it.moduleId == "metrolist_innertubex" }.consecutiveFailures)
    }
}
