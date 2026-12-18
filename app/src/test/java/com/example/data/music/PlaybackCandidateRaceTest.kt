package com.example.data.music

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackCandidateRaceTest {
    @Test fun fastSecondWinsAndCancelsSlowFirst() = runTest {
        var cancelled = false
        val result = racePlaybackCandidates(
            first = { try { awaitCancellation() } finally { cancelled = true } },
            second = { "fallback" },
        )
        assertEquals("fallback", result)
        testScheduler.runCurrent()
        assertTrue(cancelled)
    }

    @Test fun winnerDoesNotWaitForLoserThatIgnoresCancellation() = runTest {
        val result = racePlaybackCandidates(
            first = { delay(600); "primary" },
            second = { withContext(NonCancellable) { delay(2_000) }; null },
        )
        assertEquals("primary", result)
        assertEquals(600L, testScheduler.currentTime)
    }

    @Test fun missWaitsForTheOtherCandidate() = runTest {
        val gate = CompletableDeferred<String?>()
        val result = async { racePlaybackCandidates(first = { null }, second = { gate.await() }) }
        testScheduler.runCurrent()
        assertFalse(result.isCompleted)
        gate.complete("late")
        assertEquals("late", result.await())
    }

    @Test fun bothMissesReturnNull() = runTest {
        assertNull(racePlaybackCandidates<String>(first = { null }, second = { null }))
    }
}
