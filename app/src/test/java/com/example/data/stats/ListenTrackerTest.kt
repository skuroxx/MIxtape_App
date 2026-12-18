package com.example.data.stats

import com.example.data.local.ListenEntity
import com.example.data.model.PlaybackState
import com.example.data.model.TrackItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenTrackerTest {
    private fun track(id: String) =
        TrackItem(videoId = id, title = "Song $id", artist = "Artist", album = "", thumbnailUrl = "", durationSeconds = 200)

    private fun state(id: String, playing: Boolean, pos: Long, dur: Long = 200_000L, buffering: Boolean = false) =
        PlaybackState(currentTrack = track(id), isPlaying = playing, isBuffering = buffering, positionMs = pos, durationMs = dur)

    /** Plays [ms] of wall-clock time in 250 ms ticks and returns every listen reported. */
    private fun ListenTracker.run(clock: LongArray, id: String, playing: Boolean, ms: Long, buffering: Boolean = false): List<Long> {
        val out = mutableListOf<Long>()
        var t = 0L
        while (t < ms) {
            clock[0] += 250
            t += 250
            onState(state(id, playing, pos = clock[0] % 150_000L + 20_000L, buffering = buffering), clock[0])?.let { out += it.second }
        }
        return out
    }

    @Test fun thresholdRules() {
        assertEquals(30_000L, ListenTracker.requiredMs(40_000L))
        assertEquals(100_000L, ListenTracker.requiredMs(200_000L))
        assertEquals(240_000L, ListenTracker.requiredMs(20 * 60_000L))
        assertEquals(90_000L, ListenTracker.requiredMs(0L))
    }

    @Test fun listenQualifiesOnceAfterHalfTheSong() {
        val tracker = ListenTracker()
        val clock = longArrayOf(0L)
        tracker.onState(state("a", true, 0L), 0L)
        val first = tracker.run(clock, "a", playing = true, ms = 99_000L)
        assertTrue(first.isEmpty())
        val second = tracker.run(clock, "a", playing = true, ms = 20_000L)
        assertEquals(1, second.size)
        assertTrue(second[0] >= 100_000L)
    }

    @Test fun pausedAndBufferingTimeDoesNotCount() {
        val tracker = ListenTracker()
        val clock = longArrayOf(0L)
        tracker.onState(state("a", true, 0L), 0L)
        assertTrue(tracker.run(clock, "a", playing = true, ms = 50_000L).isEmpty())
        assertTrue(tracker.run(clock, "a", playing = false, ms = 200_000L).isEmpty())
        assertTrue(tracker.run(clock, "a", playing = true, ms = 20_000L, buffering = true).isEmpty())
        assertTrue(tracker.run(clock, "a", playing = true, ms = 45_000L).isEmpty())
        assertEquals(1, tracker.run(clock, "a", playing = true, ms = 10_000L).size)
    }

    @Test fun changingSongResetsTheListen() {
        val tracker = ListenTracker()
        val clock = longArrayOf(0L)
        tracker.onState(state("a", true, 0L), 0L)
        assertTrue(tracker.run(clock, "a", playing = true, ms = 90_000L).isEmpty())
        assertTrue(tracker.run(clock, "b", playing = true, ms = 90_000L).isEmpty())
        assertEquals(1, tracker.run(clock, "b", playing = true, ms = 15_000L).size)
    }

    @Test fun nothingPlayingReportsNothing() {
        assertNull(ListenTracker().onState(PlaybackState(), 1_000L))
    }

    @Test fun periodStatsCountListensPerSong() {
        fun listen(id: String, at: Long) = ListenEntity(videoId = id, title = id, artist = "A", listenedMs = 1, listenedAt = at)
        val played = listOf(listen("x", 1), listen("y", 2), listen("x", 3)).toPlayedTracks()
        assertEquals(listOf("x", "y"), played.map { it.videoId })
        assertEquals(2, played[0].playCount)
        assertNotNull(played[1].lastPlayedAt)
        assertEquals(0L, StatsPeriod.ALL.sinceMs(1_000_000_000L))
        assertEquals(1_000_000_000L - 7 * 86_400_000L, StatsPeriod.WEEK.sinceMs(1_000_000_000L))
    }
}
