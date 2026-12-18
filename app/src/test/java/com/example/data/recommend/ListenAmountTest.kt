package com.example.data.recommend

import com.example.data.local.ListenEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenAmountTest {
    private val day = 86_400_000L
    private val now = 1_000 * day

    private fun listen(ageDays: Long, heardSec: Int, durationSec: Int = 200) = ListenEntity(
        videoId = "v", title = "t", artist = "a",
        durationSeconds = durationSec, listenedMs = heardSec * 1000L, listenedAt = now - ageDays * day
    )

    @Test fun fullListenToday_countsOne() = assertEquals(1f, listenAmount(listen(0, 200), now), 0.001f)

    @Test fun halvesEveryFortyFiveDays() =
        assertEquals(0.5f, listenAmount(listen(45, 200), now), 0.001f)

    @Test fun partialListenCountsLessButNotZero() {
        val half = listenAmount(listen(0, 100), now)
        assertTrue(half in 0.7f..0.8f)
    }

    @Test fun recentBeatsOldAtEqualCompletion() =
        assertTrue(listenAmount(listen(1, 200), now) > listenAmount(listen(120, 200), now))

    @Test fun unknownLengthAndFutureTimestampAreSafe() {
        assertEquals(0.75f, listenAmount(listen(0, 90, durationSec = 0), now), 0.001f)
        assertEquals(1f, listenAmount(listen(-3, 200), now), 0.001f)
    }
}
