package com.example.canvas

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyTrackMatchTest {
    @Test fun filmSuffixStillMatches() =
        assertTrue(SpotifyTrackMatch.sameSong("Tum Hi Ho", "Arijit Singh", "Tum Hi Ho - From \"Aashiqui 2\"", "Arijit Singh, Mithoon"))
    @Test fun remixIsAnotherRecording() =
        assertFalse(SpotifyTrackMatch.sameSong("Told You So", "Brooks", "Told You So (Brooks Remix)", "Brooks"))
    @Test fun differentArtistRejected() =
        assertFalse(SpotifyTrackMatch.sameSong("Hello", "Adele", "Hello", "Lionel Richie"))
}
