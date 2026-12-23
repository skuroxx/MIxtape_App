package com.example.data.playlist

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistIdentityTest {
    private fun same(es: String, eid: String, et: String, ns: String, nid: String, nt: String) =
        PlaylistIdentity.isSameImport(es, eid, et, ns, nid, nt)

    @Test fun theSameIdIsTheSamePlaylistEvenAfterARename() =
        assertTrue(same("YouTube Music", "PL1", "Old name", "YouTube Music", "PL1", "New name"))

    @Test fun differentIdsAreDifferentPlaylistsEvenWithTheSameTitle() =
        assertFalse(same("Spotify", "A", "Road trip", "Spotify", "B", "Road trip"))

    @Test fun aCopySavedBeforeIdsWereKeptMatchesByTitle() =
        assertTrue(same("Spotify", "", " road trip ", "Spotify", "B", "Road trip"))

    @Test fun differentServicesNeverMatch() =
        assertFalse(same("Spotify", "A", "Mix", "YouTube Music", "A", "Mix"))

    @Test fun withoutAnyIdTheTitleDecides() {
        assertTrue(same("Spotify", "", "Mix", "Spotify", "", "MIX"))
        assertFalse(same("Spotify", "", "Mix", "Spotify", "", "Other"))
    }

    @Test fun aBackupPlaylistIsPresentByIdOrByTitleAndSongs() {
        assertTrue(PlaylistIdentity.isAlreadyPresent("a", "X", setOf("1"), "a", "Y", setOf("9")))
        assertTrue(PlaylistIdentity.isAlreadyPresent("a", "Mix", setOf("1", "2"), "b", " mix ", setOf("2", "1")))
        assertFalse(PlaylistIdentity.isAlreadyPresent("a", "Mix", setOf("1", "2"), "b", "Mix", setOf("1", "3")))
    }
}
