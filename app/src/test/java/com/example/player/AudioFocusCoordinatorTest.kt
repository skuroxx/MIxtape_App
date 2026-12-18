package com.example.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFocusCoordinatorTest {

    @Test
    fun explicitPause_abandonsFocusAndClearsResumeOnFocusGain() {
        val coordinator = AudioFocusCoordinator()
        var platformRequests = 0
        var platformAbandons = 0

        assertTrue(coordinator.requestFocus {
            platformRequests++
            AudioFocusCoordinator.RequestResult.GRANTED
        })
        assertTrue(coordinator.hasFocus)
        assertEquals(1, platformRequests)

        // Second request while already focused does not hit platform again
        assertTrue(coordinator.requestFocus {
            platformRequests++
            AudioFocusCoordinator.RequestResult.GRANTED
        })
        assertEquals(1, platformRequests)

        // User pauses: must immediately abandon audio focus so paused service does not hold focus
        coordinator.onExplicitPause { platformAbandons++ }
        assertFalse(coordinator.hasFocus)
        assertFalse(coordinator.resumeOnFocusGain)
        assertEquals(1, platformAbandons)

        // Redundant explicit pause when unfocused is a no-op
        coordinator.onExplicitPause { platformAbandons++ }
        assertEquals(1, platformAbandons)
    }

    @Test
    fun transientFocusLoss_keepsResumeArmedUntilFocusGain() {
        val coordinator = AudioFocusCoordinator()
        var platformAbandons = 0

        assertTrue(coordinator.requestFocus { AudioFocusCoordinator.RequestResult.GRANTED })
        coordinator.onTransientFocusLoss(wasPlaying = true)
        assertFalse(coordinator.hasFocus)
        assertTrue(coordinator.resumeOnFocusGain)
        assertEquals(0, platformAbandons)

        // Second transient notification after already paused keeps resume armed
        coordinator.onTransientFocusLoss(wasPlaying = false)
        assertTrue(coordinator.resumeOnFocusGain)

        // Delayed regain triggers auto-resume once
        assertTrue(coordinator.onFocusGain())
        assertTrue(coordinator.hasFocus)
        assertFalse(coordinator.resumeOnFocusGain)
    }

    @Test
    fun delayedGrantAndPermanentLoss_behaveCorrectly() {
        val coordinator = AudioFocusCoordinator()
        var platformAbandons = 0

        assertFalse(coordinator.requestFocus { AudioFocusCoordinator.RequestResult.DELAYED })
        assertFalse(coordinator.hasFocus)
        assertTrue(coordinator.resumeOnFocusGain)

        // Permanent loss before delayed gain arrives clears resume and abandons focus
        coordinator.onPermanentFocusLoss { platformAbandons++ }
        assertFalse(coordinator.hasFocus)
        assertFalse(coordinator.resumeOnFocusGain)
        assertEquals(1, platformAbandons)

        // Even if focus later fires, it must not auto-resume after permanent loss
        assertFalse(coordinator.onFocusGain())
    }

    @Test
    fun delayedGrant_thenExplicitPause_abandonsRequestAndLateGainDoesNotResume() {
        val coordinator = AudioFocusCoordinator()
        var platformAbandons = 0

        assertFalse(coordinator.requestFocus { AudioFocusCoordinator.RequestResult.DELAYED })
        coordinator.onExplicitPause { platformAbandons++ }
        assertEquals(1, platformAbandons)
        assertFalse(coordinator.onFocusGain())
    }
}
