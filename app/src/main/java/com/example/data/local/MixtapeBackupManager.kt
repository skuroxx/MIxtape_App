package com.example.data.local

import com.example.data.playlist.PlaylistStore
import com.example.data.playlist.SavedPlaylist
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.max

@Serializable
data class BackupTrack(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val thumbnailUrl: String = "",
    val durationSeconds: Int = 0,
    val isLiked: Boolean = false,
    val likedAt: Long = 0L,
    val lastPlayedAt: Long = 0L,
    val playCount: Int = 0
)

@Serializable
data class BackupVisualAudioPrefs(
    val uiTheme: String = "Glass UI",
    val themeMode: String = "AMOLED",
    val selectedPalette: String = "Cobalt",
    val useBoldFonts: Boolean = true,
    val playerLayoutPreset: String = "Full-Bleed Art",
    val lyricsTextStyle: String = "SF Pro Bold",
    val audioNormalization: Boolean = false,
    val loudnessTargetLufs: Int = -14,
    val soundStudioClarity: Boolean = false,
    val soundClarityStrength: Float = 1f,
    val soundPreferJioSaavn: Boolean = false,
    val soundBassPunch: String = "OFF",
    val crossfadeSeconds: Int = 0,
    val crossfadeCurve: String = "Smooth S-Curve",
    val prefetchOnMobileData: String = "Smaller lookahead",
    val djTransition: Boolean = true,
    val skipSilence: Boolean = false,
    val skipIntrosOutros: Boolean = false,
    val cacheLikedSongs: Boolean = true,
    val cacheTopPlayedSongs: Boolean = true,
    val spotifyCanvas: Boolean = true,
    val spotifyLyrics: Boolean = true,
    val trackEqPresets: Map<String, String> = emptyMap()
)

@Serializable
data class MixtapeBackupSnapshot(
    val formatVersion: Int = 48,
    val exportedAtMs: Long = System.currentTimeMillis(),
    val playlists: List<SavedPlaylist> = emptyList(),
    val tracks: List<BackupTrack> = emptyList(),
    val prefs: BackupVisualAudioPrefs = BackupVisualAudioPrefs()
)

data class BackupRestoreSummary(
    val playlistsRestored: Int,
    val tracksMerged: Int
)

/**
 * Pure JSON serializer/deserializer for `.mixtape` full library & preference backups.
 * Never exports sensitive credentials (e.g., Spotify `sp_dc` cookies).
 */
object MixtapeBackupManager {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encodeSnapshot(snapshot: MixtapeBackupSnapshot): String = json.encodeToString(snapshot)

    fun decodeSnapshot(rawJson: String): Result<MixtapeBackupSnapshot> = runCatching {
        val snap = json.decodeFromString<MixtapeBackupSnapshot>(rawJson.trim())
        require(snap.formatVersion >= 1) { "Unsupported backup format version" }
        snap
    }

    fun buildSnapshot(
        playlists: List<SavedPlaylist>,
        tracks: List<CachedTrackEntity>,
        settings: com.example.data.model.UserSettings
    ): MixtapeBackupSnapshot {
        val cleanPlaylists = playlists.filterNot { it.id == LocalMusic.PLAYLIST_ID }
        val backupTracks = tracks.map {
            BackupTrack(
                videoId = it.videoId,
                title = it.title,
                artist = it.artist,
                album = it.album,
                thumbnailUrl = it.thumbnailUrl,
                durationSeconds = it.durationSeconds,
                isLiked = it.isLiked,
                likedAt = it.likedAt,
                lastPlayedAt = it.lastPlayedAt,
                playCount = it.playCount
            )
        }
        val prefs = BackupVisualAudioPrefs(
            uiTheme = settings.uiTheme,
            themeMode = settings.themeMode,
            selectedPalette = settings.selectedPalette,
            useBoldFonts = settings.useBoldFonts,
            playerLayoutPreset = settings.playerLayoutPreset,
            lyricsTextStyle = settings.lyricsTextStyle,
            audioNormalization = settings.audioNormalization,
            loudnessTargetLufs = settings.loudnessTargetLufs,
            soundStudioClarity = settings.soundStudioClarity,
            soundClarityStrength = settings.soundClarityStrength,
            soundPreferJioSaavn = settings.soundPreferJioSaavn,
            soundBassPunch = settings.soundBassPunch,
            crossfadeSeconds = settings.crossfadeSeconds,
            crossfadeCurve = settings.crossfadeCurve,
            prefetchOnMobileData = settings.prefetchOnMobileData,
            djTransition = settings.djTransition,
            skipSilence = settings.skipSilence,
            skipIntrosOutros = settings.skipIntrosOutros,
            cacheLikedSongs = settings.cacheLikedSongs,
            cacheTopPlayedSongs = settings.cacheTopPlayedSongs,
            spotifyCanvas = settings.spotifyCanvas,
            spotifyLyrics = settings.spotifyLyrics,
            trackEqPresets = settings.trackEqPresets
        )
        return MixtapeBackupSnapshot(
            playlists = cleanPlaylists,
            tracks = backupTracks,
            prefs = prefs
        )
    }

    suspend fun restoreIntoApp(
        snapshot: MixtapeBackupSnapshot,
        dao: MusicDao,
        playlistStore: PlaylistStore,
        preferences: PreferencesRepository
    ): BackupRestoreSummary {
        var tracksMerged = 0
        for (bt in snapshot.tracks) {
            if (bt.videoId.isBlank()) continue
            val existing = dao.getTrackById(bt.videoId)
            val merged = CachedTrackEntity(
                videoId = bt.videoId,
                title = bt.title.ifBlank { existing?.title.orEmpty() },
                artist = bt.artist.ifBlank { existing?.artist.orEmpty() },
                album = bt.album.ifBlank { existing?.album.orEmpty() },
                thumbnailUrl = bt.thumbnailUrl.ifBlank { existing?.thumbnailUrl.orEmpty() },
                durationSeconds = max(bt.durationSeconds, existing?.durationSeconds ?: 0),
                isLiked = bt.isLiked || (existing?.isLiked == true),
                likedAt = max(bt.likedAt, existing?.likedAt ?: 0L),
                lastPlayedAt = max(bt.lastPlayedAt, existing?.lastPlayedAt ?: 0L),
                playCount = max(bt.playCount, existing?.playCount ?: 0)
            )
            dao.upsertTrack(merged)
            tracksMerged++
        }

        var playlistsRestored = 0
        for (pl in snapshot.playlists) {
            if (pl.title.isBlank() || pl.tracks.isEmpty()) continue
            // keeps the playlist's own id, so restoring the same backup again does not add a second copy
            if (playlistStore.restore(pl)) playlistsRestored++
        }

        preferences.updateSettings { cur ->
            val p = snapshot.prefs
            cur.copy(
                uiTheme = p.uiTheme,
                themeMode = p.themeMode,
                selectedPalette = p.selectedPalette,
                useBoldFonts = p.useBoldFonts,
                playerLayoutPreset = p.playerLayoutPreset,
                fullScreenArtwork = p.playerLayoutPreset != "Classic Album Card",
                lyricsTextStyle = p.lyricsTextStyle,
                audioNormalization = p.audioNormalization,
                loudnessTargetLufs = p.loudnessTargetLufs,
                soundStudioClarity = p.soundStudioClarity,
                soundClarityStrength = p.soundClarityStrength,
                soundPreferJioSaavn = p.soundPreferJioSaavn,
                soundBassPunch = p.soundBassPunch,
                crossfadeSeconds = p.crossfadeSeconds,
                crossfadeCurve = p.crossfadeCurve,
                prefetchOnMobileData = p.prefetchOnMobileData,
                djTransition = p.djTransition,
                skipSilence = p.skipSilence,
                skipIntrosOutros = p.skipIntrosOutros,
                cacheLikedSongs = p.cacheLikedSongs,
                cacheTopPlayedSongs = p.cacheTopPlayedSongs,
                spotifyCanvas = p.spotifyCanvas,
                spotifyLyrics = p.spotifyLyrics,
                trackEqPresets = cur.trackEqPresets + p.trackEqPresets
            )
        }
        return BackupRestoreSummary(playlistsRestored = playlistsRestored, tracksMerged = tracksMerged)
    }
}
