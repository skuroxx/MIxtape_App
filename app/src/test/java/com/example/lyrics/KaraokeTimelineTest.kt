package com.example.lyrics

import com.example.lyrics.card.KaraokeFrame
import com.example.lyrics.card.KaraokeTimeline
import com.example.lyrics.model.SyncedLine
import com.example.lyrics.model.SyncedWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KaraokeTimelineTest {
    private val lines = listOf("hello big world", "second line here", "third")
    private val synced = listOf(
        SyncedLine(
            t = 10f, e = 13f, text = "hello big world",
            words = listOf(
                SyncedWord(10f, 11f, "hello"),
                SyncedWord(11f, 12f, "big"),
                SyncedWord(12f, 13f, "world")
            )
        ),
        SyncedLine(t = 13f, e = 16f, text = "second line here"),
        SyncedLine(t = 16f, e = 18f, text = "third")
    )

    @Test
    fun clipSpansSelectedLinesWithLeadInAndTail() {
        val clip = KaraokeTimeline.build(lines, synced, listOf(0, 1), offsetMs = 0L, durationMs = 200_000L)
        assertNotNull(clip)
        assertEquals(10_000L - KaraokeTimeline.LEAD_IN_MS, clip!!.startMs)
        assertEquals(16_000L + KaraokeTimeline.TAIL_MS, clip.endMs)
        assertEquals(10_000L, clip.firstLineMs)
    }

    @Test
    fun lyricsOffsetMovesTheAudioClock() {
        // a line is sung when audioPosition + offset >= t, so with +500 the line sits 500 ms earlier in the audio
        val clip = KaraokeTimeline.build(lines, synced, listOf(0), offsetMs = 500L, durationMs = 0L)!!
        assertEquals(9_500L, clip.firstLineMs)
    }

    @Test
    fun wordTimingDrivesCharacterProgress() {
        val clip = KaraokeTimeline.build(lines, synced, listOf(0), 0L, 0L)!!
        val line = clip.lines[0]
        assertEquals(0f, line.sungChars(9_000L), 0.001f)
        assertEquals(5f, line.sungChars(11_000L), 0.001f)           // "hello" finished
        assertEquals(7.5f, line.sungChars(11_500L), 0.01f)           // halfway through "big" (chars 6..9)
        assertEquals(line.text.length.toFloat(), line.sungChars(13_000L), 0.001f)
    }

    @Test
    fun lineLevelTimingSweepsLinearly() {
        val clip = KaraokeTimeline.build(lines, synced, listOf(1), 0L, 0L)!!
        val line = clip.lines[0]
        val half = line.sungChars(14_500L)
        assertEquals(line.text.length / 2f, half, 0.6f)
    }

    @Test
    fun frameProgressIsClampedToTheClip() {
        val clip = KaraokeTimeline.build(lines, synced, listOf(0, 1, 2), 0L, 200_000L)!!
        assertEquals(0f, KaraokeFrame(clip, clip.startMs - 5_000L).progress, 0.0001f)
        assertEquals(1f, KaraokeFrame(clip, clip.endMs + 5_000L).progress, 0.0001f)
        assertTrue(KaraokeFrame(clip, (clip.startMs + clip.endMs) / 2).progress in 0.45f..0.55f)
    }

    @Test
    fun clipIsCappedToStoryLengthAndSongEnd() {
        val long = (0 until 40).map { SyncedLine(t = it * 3f, e = it * 3f + 3f, text = "line $it") }
        val texts = long.map { it.text }
        val clip = KaraokeTimeline.build(texts, long, (0 until 40).toList(), 0L, 100_000L)!!
        assertTrue(clip.durationMs <= KaraokeTimeline.MAX_CLIP_MS)
        val short = KaraokeTimeline.build(lines, synced, listOf(2), 0L, 18_200L)!!
        assertTrue(short.endMs <= 18_200L)
    }

    @Test
    fun unsyncedLyricsGiveNoClip() {
        assertNull(KaraokeTimeline.build(lines, null, listOf(0), 0L, 0L))
        assertNull(KaraokeTimeline.build(lines, synced.take(2), listOf(0), 0L, 0L))
    }
}
