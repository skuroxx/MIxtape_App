package com.example.lyrics

import com.example.lyrics.engine.LyricsEngine
import com.example.lyrics.model.SyncedLine
import com.example.lyrics.model.SyncedLyrics
import org.junit.Assert.assertSame
import org.junit.Assert.assertNotSame
import org.junit.Test

class LyricsStateReuseTest {
    private fun line(t: Float, e: Float) = SyncedLine(t = t, e = e, text = "line $t", words = emptyList())

    @Test
    fun idleLinesKeepTheirInstanceBetweenTicks() {
        val lyrics = SyncedLyrics(lines = listOf(line(0f, 2f), line(4f, 6f), line(8f, 10f), line(12f, 14f)))
        val engine = LyricsEngine()
        val first = engine.computeState(lyrics, 4.5f)
        val second = engine.computeState(lyrics, 4.55f, first)
        // line 3 is idle and at the same distance on both ticks: same object, nothing to recompose
        assertSame(first[3], second[3])
        // the sung line is rebuilt every tick
        assertNotSame(first[1], second[1])
    }

    @Test
    fun linesAreRebuiltWhenTheirDistanceChanges() {
        val lyrics = SyncedLyrics(lines = listOf(line(0f, 2f), line(4f, 6f), line(8f, 10f), line(12f, 14f)))
        val engine = LyricsEngine()
        val first = engine.computeState(lyrics, 4.5f)
        val later = engine.computeState(lyrics, 8.5f, first)
        assertNotSame(first[3], later[3])
    }
}
