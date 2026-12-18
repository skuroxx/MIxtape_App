package com.example.lyrics

import com.example.lyrics.engine.LyricsEngine
import com.example.lyrics.model.SyncedLine
import com.example.lyrics.model.SyncedLyrics
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sung lines must be flagged `isPast` so the pane can keep them white (Apple Music), and only then. */
class LyricsPastStateTest {
    private fun line(t: Float, e: Float) = SyncedLine(t = t, e = e, text = "line $t", words = emptyList())
    private val four = SyncedLyrics(lines = listOf(line(0f, 2f), line(4f, 6f), line(8f, 10f), line(12f, 14f)))

    @Test
    fun nothingIsPastBeforeTheFirstLine() {
        assertTrue(LyricsEngine().computeState(four, -1f).none { it.isPast })
    }

    @Test
    fun linesBeforeTheSungOneArePastAndTheRestAreNot() {
        val s = LyricsEngine().computeState(four, 4.5f)
        assertTrue(s[0].isPast)
        assertFalse(s[1].isPast)
        assertTrue(s[1].isActive)
        assertFalse(s[2].isPast)
        assertFalse(s[3].isPast)
    }

    @Test
    fun aLineJustSungStaysLitUntilTheNextStartsAndOnlyThenTurnsPast() {
        val engine = LyricsEngine()
        val held = engine.computeState(four, 7.0f)
        assertTrue(held[1].isActive)
        assertFalse(held[1].isPast)
        val next = engine.computeState(four, 8.5f, held)
        assertTrue(next[1].isPast)
        assertFalse(next[1].isActive)
    }

    @Test
    fun reuseNeverKeepsAStaleSideWhenDistanceStaysTheSame() {
        val engine = LyricsEngine()
        val three = SyncedLyrics(lines = listOf(line(0f, 1f), line(2f, 3f), line(4f, 5f)))
        val atFirst = engine.computeState(three, 0.5f)          // line 1 is one ahead of the sung line
        val atThird = engine.computeState(three, 4.5f, atFirst) // line 1 is one behind it: same distance, other side
        assertFalse(atFirst[1].isPast)
        assertTrue(atThird[1].isPast)
        assertNotSame(atFirst[1], atThird[1])
    }

    @Test
    fun idleLinesStillShareTheirInstanceBetweenTicks() {
        val engine = LyricsEngine()
        val first = engine.computeState(four, 4.5f)
        val second = engine.computeState(four, 4.55f, first)
        assertSame(first[3], second[3])
        assertSame(first[0], second[0])
    }
}
