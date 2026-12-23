package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CachedTrackEntity
import com.example.data.model.BrowseCard
import com.example.data.model.BrowseItemType
import com.example.data.model.HomeShelf
import com.example.data.model.LyricsState
import com.example.data.model.MoodFilter
import com.example.data.model.PlaybackState
import com.example.data.model.TrackItem
import com.example.data.model.UiState
import com.example.data.model.UserSettings
import com.example.lyrics.model.SyncedLine
import com.example.lyrics.model.SyncedLyrics
import com.example.player.AudioCache
import com.example.player.MusicPlaybackService
import com.example.player.PlaybackSessionStore
import com.example.ui.components.meshFromBitmap
import com.example.ui.screens.DiscoverScreen
import com.example.ui.screens.NowPlayingSheet
import com.example.ui.settings.AboutSettingsScreen
import com.example.ui.settings.LibrarySettingsScreen
import com.example.ui.theme.LocalAlbumColorState
import com.example.ui.theme.MixtapeCobalt
import com.example.ui.theme.PulseTubeTheme
import com.example.ui.theme.rememberActiveAlbumColorCoordinator
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppLaunchSmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun musicPlaybackService_createAndDestroyWithoutCrashing() {
        val serviceController = Robolectric.buildService(MusicPlaybackService::class.java).create()
        serviceController.destroy()
    }

    @Test
    fun mainActivity_createStartResumeDestroyWithoutCrashing() {
        val activityController = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        activityController.pause().stop().destroy()
    }

    @Test
    fun discoverScreen_scrolledWithDuplicateIdsInShelvesAndRecents_rendersWithoutCrashing() {
        val track1 = TrackItem("v1", "Song One", "Artist A", "Album", "https://example.com/1.jpg", 180)
        val track2 = TrackItem("v2", "Song Two", "Artist B", "Album", "https://example.com/2.jpg", 200)
        val songShelf = HomeShelf(
            title = "Quick picks",
            subtitle = "Curated",
            items = listOf(BrowseCard("v1", "Song One", "Artist A", "", BrowseItemType.SONG))
        )
        val albumShelfWithDuplicateCardIds = HomeShelf(
            title = "Albums",
            subtitle = "Trending",
            items = listOf(
                BrowseCard("dup_album", "Album One", "Artist", "", BrowseItemType.ALBUM),
                BrowseCard("dup_album", "Album One Duplicate", "Artist", "", BrowseItemType.ALBUM)
            )
        )
        composeRule.setContent {
            val (colorState, accent) = rememberActiveAlbumColorCoordinator(
                artworkUrl = null,
                trackId = "v1",
                enabled = true,
                fallbackColor = MixtapeCobalt
            )
            PulseTubeTheme(songAccent = accent) {
                androidx.compose.runtime.CompositionLocalProvider(LocalAlbumColorState provides colorState) {
                    DiscoverScreen(
                        homeState = UiState.Success(listOf(songShelf, albumShelfWithDuplicateCardIds)),
                        moodFilters = listOf(MoodFilter("All", ""), MoodFilter("Focus", "focus")),
                        selectedMood = MoodFilter("All", ""),
                        moodTracksState = null,
                        recentlyPlayed = listOf(
                            CachedTrackEntity("v1", "Song One", "Artist A", "Album", "", 180, lastPlayedAt = 100L),
                            CachedTrackEntity("v2", "Song Two", "Artist B", "Album", "", 200, lastPlayedAt = 90L),
                            CachedTrackEntity("v2", "Song Two Dup", "Artist B", "Album", "", 200, lastPlayedAt = 80L)
                        ),
                        playbackState = PlaybackState(currentTrack = track1, queue = listOf(track1, track2), currentIndex = 0),
                        likedIds = setOf("v1"),
                        likedTracks = listOf(track1, track2),
                        onSelectMood = {},
                        onRefresh = {},
                        onShuffleAll = {},
                        onOpenSettings = {},
                        onPlayTrack = { _, _ -> },
                        onOpenCollection = {},
                        onToggleLike = {},
                        onAddToQueue = {},
                        bottomContentPadding = androidx.compose.ui.unit.Dp(0f)
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("discover_screen").performScrollToNode(hasText("Albums"))
        composeRule.waitForIdle()
    }

    @Test
    fun discoverScreen_moodSectionWithDuplicateVideoIds_rendersWithoutCrashing() {
        val track1 = TrackItem("v1", "Song One", "Artist A", "Album", "https://example.com/1.jpg", 180)
        composeRule.setContent {
            val (colorState, accent) = rememberActiveAlbumColorCoordinator(
                artworkUrl = null,
                trackId = "v1",
                enabled = true,
                fallbackColor = MixtapeCobalt
            )
            PulseTubeTheme(songAccent = accent) {
                androidx.compose.runtime.CompositionLocalProvider(LocalAlbumColorState provides colorState) {
                    DiscoverScreen(
                        homeState = UiState.Success(emptyList()),
                        moodFilters = listOf(MoodFilter("All", ""), MoodFilter("Focus", "focus")),
                        selectedMood = MoodFilter("Focus", "focus"),
                        moodTracksState = UiState.Success(listOf(track1, track1)),
                        recentlyPlayed = emptyList(),
                        playbackState = PlaybackState(currentTrack = track1, queue = listOf(track1), currentIndex = 0),
                        likedIds = setOf("v1"),
                        onSelectMood = {},
                        onRefresh = {},
                        onShuffleAll = {},
                        onOpenSettings = {},
                        onPlayTrack = { _, _ -> },
                        onOpenCollection = {},
                        onToggleLike = {},
                        onAddToQueue = {},
                        bottomContentPadding = androidx.compose.ui.unit.Dp(0f)
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("discover_screen").performScrollToIndex(3)
        composeRule.waitForIdle()
    }

    @Test
    fun nowPlayingSheet_search_library_detail_withDuplicates_renderWithoutCrashing() {
        val track1 = TrackItem("v1", "Song One", "Artist A", "Album", "https://example.com/1.jpg", 180)
        val synced = SyncedLyrics(
            source = "Test",
            lines = listOf(SyncedLine(0f, 3f, "Hello world"), SyncedLine(3f, 6f, "Second line"))
        )
        composeRule.setContent {
            val (colorState, accent) = rememberActiveAlbumColorCoordinator(
                artworkUrl = null,
                trackId = "v1",
                enabled = true,
                fallbackColor = MixtapeCobalt
            )
            PulseTubeTheme(songAccent = accent) {
                androidx.compose.runtime.CompositionLocalProvider(LocalAlbumColorState provides colorState) {
                    NowPlayingSheet(
                        playbackState = PlaybackState(
                            currentTrack = track1,
                            queue = listOf(track1, track1),
                            currentIndex = 0,
                            durationMs = 180_000L,
                            positionMs = 15_000L,
                            lyricsState = LyricsState.Loaded("Hello world\nSecond line", "Test", synced)
                        ),
                        isLiked = true,
                        onCollapse = {},
                        onTogglePlayPause = {},
                        onSeekTo = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onToggleShuffle = {},
                        onCycleRepeat = {},
                        onToggleLike = {},
                        onSelectQueueIndex = {},
                        onRemoveQueueIndex = {},
                        onRetryStream = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(Color.RED)
        assertNotNull(meshFromBitmap(bmp, 42))
    }

    @Test
    fun aboutDiagnosticsAndLibrarySettingsAndLegacySession_workWithoutCrashing() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("mixtape_playback_session", Context.MODE_PRIVATE)
        prefs.edit().putString(
            "session_v1",
            """{"items":[{"trackId":"v1","title":"Song","artist":"Art"}],"index":0,"positionMs":12000}"""
        ).commit()
        val loaded = PlaybackSessionStore(ctx).load()
        assertNotNull(loaded)

        AudioCache.preInit(ctx)
        AudioCache.sizeBytes(ctx)
        AudioCache.clear(ctx)

        composeRule.setContent {
            PulseTubeTheme {
                AboutSettingsScreen(
                    playbackState = PlaybackState(),
                    settings = UserSettings(),
                    onBack = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Playback & Source Diagnostics"))
        composeRule.onNodeWithText("Playback & Source Diagnostics").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Close").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun librarySettingsScreen_clearCacheDoesNotCrash() {
        composeRule.setContent {
            PulseTubeTheme {
                LibrarySettingsScreen(
                    settings = UserSettings(),
                    onUpdateSettings = {},
                    onBack = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Clear Everything above and temporary files"))
        composeRule.onNodeWithText("Clear Everything above and temporary files").performClick()
        // clearing now asks first: confirm in the dialog
        composeRule.onNodeWithText("Clear").performClick()
        composeRule.waitForIdle()
    }
}
