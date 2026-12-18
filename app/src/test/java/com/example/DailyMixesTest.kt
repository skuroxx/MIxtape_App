package com.example

import com.example.data.model.TrackItem
import com.example.data.recommend.buildDailyMixes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyMixesTest {
    private fun track(id: String, artist: String) =
        TrackItem(videoId = id, title = "Song $id", artist = artist, album = "", thumbnailUrl = "", durationSeconds = 180)

    private fun library(n: Int) = (1..n).map { track("v$it", "Artist ${it % 6}") }

    @Test fun tooSmallLibraryGivesNoMixes() {
        assertTrue(buildDailyMixes(library(3), emptyList(), dayKey = 1).isEmpty())
    }

    @Test fun smallLibraryGivesFewerMixes() {
        val mixes = buildDailyMixes(library(10), emptyList(), dayKey = 1)
        assertEquals(2, mixes.size)
    }

    @Test fun largeLibraryGivesThreeMixesWithoutDuplicatesAcrossThem() {
        val mixes = buildDailyMixes(library(60), emptyList(), dayKey = 1)
        assertEquals(3, mixes.size)
        val all = mixes.flatMap { m -> m.tracks.map { it.videoId } }
        assertEquals(all.size, all.toSet().size)
    }

    @Test fun mixIsStableWithinADayAndChangesNextDay() {
        val lib = library(60)
        val a = buildDailyMixes(lib, emptyList(), dayKey = 100).first().tracks.map { it.videoId }
        val b = buildDailyMixes(lib, emptyList(), dayKey = 100).first().tracks.map { it.videoId }
        val c = buildDailyMixes(lib, emptyList(), dayKey = 101).first().tracks.map { it.videoId }
        assertEquals(a, b)
        assertTrue(a != c)
    }

    @Test fun recentAndLikedAreDeduplicated() {
        val lib = library(20)
        val mixes = buildDailyMixes(lib, lib, dayKey = 1)
        val total = mixes.sumOf { it.tracks.size }
        assertTrue(total <= 20)
    }
}
