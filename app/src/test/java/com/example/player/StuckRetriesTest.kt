package com.example.player

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StuckRetriesTest {
    private val ready = Player.STATE_READY

    @Test fun forgetsAfterLongHealthyPlayback() = assertTrue(shouldForgetStuckRetries(2, ready, 100_000L, 10_000L))

    @Test fun keepsCountRightAfterARecovery() = assertFalse(shouldForgetStuckRetries(1, ready, 20_000L, 10_000L))

    @Test fun keepsCountWhileStillBuffering() =
        assertFalse(shouldForgetStuckRetries(1, Player.STATE_BUFFERING, 100_000L, 10_000L))

    @Test fun nothingToForgetAtZero() = assertFalse(shouldForgetStuckRetries(0, ready, 100_000L, 0L))
}
