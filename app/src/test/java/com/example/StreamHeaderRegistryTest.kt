package com.example

import com.example.player.StreamHeaderRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class StreamHeaderRegistryTest {

    /**
     * The playing song's headers are re-registered (cache hit, prefetch) as an equal but NEW map. Eviction used to
     * compare by identity, so it dropped the playing stream's entry and its next range request lost its headers.
     */
    @Test
    fun playingStreamSurvivesEvictionAfterReRegistration() {
        StreamHeaderRegistry.clear()
        val playing = "https://cdn.example.invalid/stream/playing"
        StreamHeaderRegistry.register(playing, mapOf("User-Agent" to "UA-playing"))
        StreamHeaderRegistry.register(playing, mapOf("User-Agent" to "UA-playing"), setAsActive = false)
        repeat(120) {
            StreamHeaderRegistry.register("https://cdn.example.invalid/stream/other$it", mapOf("User-Agent" to "UA-$it"), setAsActive = false)
        }
        assertEquals("UA-playing", StreamHeaderRegistry.getHeaders(playing)["User-Agent"])
    }
}
