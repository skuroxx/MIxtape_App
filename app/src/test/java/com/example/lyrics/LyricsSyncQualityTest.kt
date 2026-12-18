package com.example.lyrics

import com.example.lyrics.engine.LyricsSyncMode
import com.example.lyrics.engine.LyricsSyncQuality
import com.example.lyrics.engine.asLineLevel
import com.example.lyrics.model.SyncedLine
import com.example.lyrics.model.SyncedLyrics
import com.example.lyrics.model.SyncedWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsSyncQualityTest {

    private fun line(t: Float, e: Float, text: String, words: List<SyncedWord> = emptyList()) =
        SyncedLine(t = t, e = e, text = text, words = words)

    private fun wordedLine(t: Float): SyncedLine {
        val words = listOf(
            SyncedWord(t, t + 0.6f, "hello"),
            SyncedWord(t + 0.7f, t + 1.3f, "darkness"),
            SyncedWord(t + 1.4f, t + 2.0f, "my")
        )
        return line(t, t + 2.2f, "hello darkness my", words)
    }

    @Test fun realWordTimings_useTheWordAnimation() {
        val lyrics = SyncedLyrics(
            lines = (0 until 8).map { wordedLine(it * 4f) },
            hasWordSync = true, realWordSync = true, isTimeSynced = true
        )
        assertEquals(LyricsSyncMode.WORD, LyricsSyncQuality.modeOf(lyrics))
    }

    @Test fun lineOnlyTimings_fallBackToStatic() {
        val lyrics = SyncedLyrics(
            lines = (0 until 8).map { line(it * 4f, it * 4f + 3.5f, "line number $it") },
            isTimeSynced = true
        )
        assertEquals(LyricsSyncMode.LINE, LyricsSyncQuality.modeOf(lyrics))
    }

    @Test fun estimatedWords_areNotTreatedAsRealWordSync() {
        // the normalizer fills in estimated words for line-synced lyrics, but realWordSync stays false
        val lyrics = SyncedLyrics(
            lines = (0 until 8).map { wordedLine(it * 4f) },
            hasWordSync = true, realWordSync = false, isTimeSynced = true
        )
        assertEquals(LyricsSyncMode.LINE, LyricsSyncQuality.modeOf(lyrics))
    }

    @Test fun untimedText_staysPlain() {
        val lyrics = SyncedLyrics(
            lines = (0 until 8).map { line(it * 4f, it * 4f + 4f, "line $it") },
            isTimeSynced = false
        )
        assertEquals(LyricsSyncMode.NONE, LyricsSyncQuality.modeOf(lyrics))
        assertEquals(LyricsSyncMode.NONE, LyricsSyncQuality.modeOf(SyncedLyrics.EMPTY))
    }

    @Test fun everyLineOnTheSameStamp_staysPlain() {
        val lyrics = SyncedLyrics(
            lines = (0 until 8).map { line(0.1f, 0.6f, "line $it") },
            isTimeSynced = true
        )
        assertEquals(LyricsSyncMode.NONE, LyricsSyncQuality.modeOf(lyrics))
    }

    @Test fun wordsAllOnOneInstant_fallBackToStatic() {
        val fake = (0 until 8).map { i ->
            val t = i * 4f
            line(t, t + 3f, "a b c", listOf(SyncedWord(t, t + 0.01f, "a"), SyncedWord(t, t + 0.01f, "b"), SyncedWord(t, t + 0.01f, "c")))
        }
        val lyrics = SyncedLyrics(lines = fake, hasWordSync = true, realWordSync = true, isTimeSynced = true)
        assertEquals(LyricsSyncMode.LINE, LyricsSyncQuality.modeOf(lyrics))
    }

    @Test fun asLineLevel_dropsWordsButKeepsTextAndBackgroundVocals() {
        val bg = line(1f, 2f, "ooh", listOf(SyncedWord(1f, 2f, "ooh")))
        val src = SyncedLyrics(
            lines = listOf(wordedLine(0f).copy(bg = listOf(bg))),
            hasWordSync = true, realWordSync = true
        )
        val out = src.asLineLevel()
        assertTrue(out.lines.single().words.isEmpty())
        assertEquals("hello darkness my", out.lines.single().text)
        assertEquals("ooh", out.lines.single().bg!!.single().text)
        assertTrue(out.lines.single().bg!!.single().words.isEmpty())
        assertEquals(false, out.realWordSync)
    }
}
