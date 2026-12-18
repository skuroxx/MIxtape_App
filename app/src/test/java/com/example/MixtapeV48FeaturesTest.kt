package com.example

import com.example.audio.AudioFormatSelector
import com.example.data.local.CachedTrackEntity
import com.example.data.local.MixtapeBackupManager
import com.example.data.model.UserSettings
import com.example.data.playlist.SavedPlaylist
import com.example.data.playlist.SavedTrack
import com.example.player.CrossfadeCurve
import com.example.player.CrossfadeVolumeCurve
import com.example.player.SponsorBlockClient
import com.example.ui.theme.LyricsTextStyleOptions
import com.example.ui.theme.PlayerLayoutPresetOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MixtapeV48FeaturesTest {

    @Test
    fun replayGain_adjustsSmoothlyForTargetLufsWithoutClipping() {
        val gain14 = AudioFormatSelector.computeNormalizedVolume(4.0, -14)
        val gain16 = AudioFormatSelector.computeNormalizedVolume(4.0, -16)
        val gain18 = AudioFormatSelector.computeNormalizedVolume(4.0, -18)
        assertTrue(gain14 < 1.0f)
        assertTrue(gain16 < gain14)
        assertTrue(gain18 < gain16)
        assertEquals(1.0f, AudioFormatSelector.computeNormalizedVolume(-6.0, -14), 0.001f)
    }

    @Test
    fun crossfadeCurves_preserveBoundaryMonotonicityAndBounds() {
        for (curve in CrossfadeCurve.entries) {
            val start = CrossfadeVolumeCurve.computeGains(0f, curve)
            val mid = CrossfadeVolumeCurve.computeGains(0.5f, curve)
            val end = CrossfadeVolumeCurve.computeGains(1f, curve)
            assertEquals(1f, start.outgoing, 0.01f)
            assertEquals(0f, start.incoming, 0.01f)
            assertTrue(mid.outgoing in 0.1f..0.95f)
            assertTrue(mid.incoming in 0.1f..0.98f)
            assertEquals(0f, end.outgoing, 0.01f)
            assertEquals(1f, end.incoming, 0.01f)
        }
    }

    @Test
    fun sponsorBlock_parsesSortedValidSegmentsAndIgnoresMicroSpikes() {
        val raw = """
            [
              {"category":"outro","segment":[210.5,245.0]},
              {"category":"intro","segment":[0.0,18.2]},
              {"category":"music_offtopic","segment":[50.0,50.8]}
            ]
        """.trimIndent()
        val segments = SponsorBlockClient.parseSegmentsJson(raw)
        assertEquals(2, segments.size)
        assertEquals("intro", segments[0].category)
        assertEquals(0L, segments[0].startMs)
        assertEquals(18200L, segments[0].endMs)
        assertEquals("outro", segments[1].category)
    }

    @Test
    fun backupSnapshot_roundTripsPlaylistsTracksAndExcludesSensitiveAuth() {
        val settings = UserSettings(
            uiTheme = "Material 3",
            loudnessTargetLufs = -16,
            crossfadeSeconds = 6,
            crossfadeCurve = "DJ EQ Cut",
            skipIntrosOutros = true,
            playerLayoutPreset = "Kinetic Lyrics Focus",
            lyricsTextStyle = "Editorial Serif",
            cacheTopPlayedSongs = true,
            trackEqPresets = mapOf("vid1" to "Bass Boost")
        )
        val snap = MixtapeBackupManager.buildSnapshot(
            playlists = listOf(
                SavedPlaylist(
                    id = "p1",
                    title = "Favorites",
                    tracks = listOf(SavedTrack("vid1", "Song 1", "Artist 1"))
                )
            ),
            tracks = listOf(
                CachedTrackEntity("vid1", "Song 1", "Artist 1", isLiked = true, playCount = 12)
            ),
            settings = settings
        )
        val json = MixtapeBackupManager.encodeSnapshot(snap)
        assertFalse(json.contains("sp_dc"))
        val restored = MixtapeBackupManager.decodeSnapshot(json).getOrThrow()
        assertEquals(48, restored.formatVersion)
        assertEquals(1, restored.playlists.size)
        assertEquals(12, restored.tracks.first().playCount)
        assertEquals("DJ EQ Cut", restored.prefs.crossfadeCurve)
        assertEquals(-16, restored.prefs.loudnessTargetLufs)
        assertEquals("Editorial Serif", restored.prefs.lyricsTextStyle)
    }

    @Test
    fun visualPresets_containExpectedChoices() {
        assertEquals(listOf("Full-Bleed Art", "Classic Album Card", "Kinetic Lyrics Focus"), PlayerLayoutPresetOptions)
        assertEquals(listOf("SF Pro Bold", "Clean Minimal", "Editorial Serif"), LyricsTextStyleOptions)
    }
}
