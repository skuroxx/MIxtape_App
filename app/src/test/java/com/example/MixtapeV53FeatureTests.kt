package com.example

import android.app.Activity
import android.app.WallpaperManager
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import com.example.player.ArtworkMeshPostProcessor
import com.example.player.BeatGridAnalyzer
import com.example.player.PlaybackSessionStore
import com.example.player.SavedPlaybackSession
import com.example.queue.QueueItem
import com.example.ui.theme.UiThemeOptions
import com.example.ui.theme.isMaterial3UiTheme
import com.example.wallpaper.StaticWallpaperTarget
import com.example.wallpaper.WallpaperHelper
import com.example.wallpaper.WallpaperHelper.findActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MixtapeV53FeatureTests {

    @Test
    fun beatGridAnalyzer_detectsTempoAndNudgesWithinMaxDelta() {
        val sampleRate = 8000
        val durationSec = 10
        val pcm = FloatArray(sampleRate * durationSec)
        // Generate crisp 120 BPM clicks (every 0.5 s = 4000 samples)
        for (beat in 0 until durationSec * 2) {
            val idx = beat * (sampleRate / 2)
            for (k in 0 until 240) {
                if (idx + k < pcm.size) pcm[idx + k] = 0.9f
            }
        }
        val env = BeatGridAnalyzer.computeOnsetEnvelope(pcm, sampleRate)
        assertTrue(env.isNotEmpty())

        val grid = BeatGridAnalyzer.estimateBeatGrid(env, windowOffsetMs = 100_000L)
        assertTrue(grid.bpm in 110f..130f)
        assertTrue(grid.beatTimestampsMs.isNotEmpty())

        val plan = BeatGridAnalyzer.matchCrossfadeTrigger(
            outgoingDurationMs = 110_000L,
            nominalFadeMs = 5_000L,
            outgoingGrid = grid
        )
        assertTrue(abs(plan.nudgeDeltaMs) <= BeatGridAnalyzer.MAX_NUDGE_MS)
        assertTrue(plan.matchedTriggerRemainingMs > 0L)
    }

    @Test
    fun material3Expressive_and_lockScreenArtworkPostProcessor_behaveProperly() {
        assertTrue(UiThemeOptions.contains("Material 3 Expressive"))
        assertTrue(isMaterial3UiTheme("Material 3 Expressive"))
        assertTrue(isMaterial3UiTheme("Material 3")) // legacy upgrade compatibility
        assertFalse(isMaterial3UiTheme("Current UI"))

        val src = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(120, 72, 130))
        }
        val processed = ArtworkMeshPostProcessor.applyAppleMeshCard(src)
        assertEquals(128, processed.width)
        assertEquals(128, processed.height)
    }

    @Test
    fun wallpaperHelper_resolvesFallbackArt_rendersMeshAndUnwrapsActivity() = runBlocking {
        assertEquals(WallpaperManager.FLAG_SYSTEM, StaticWallpaperTarget.HOME.flags)
        assertEquals(WallpaperManager.FLAG_LOCK, StaticWallpaperTarget.LOCK.flags)
        assertEquals(WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK, StaticWallpaperTarget.BOTH.flags)

        val app = RuntimeEnvironment.getApplication()
        PlaybackSessionStore(app).save(
            SavedPlaybackSession(
                items = listOf(
                    QueueItem(
                        trackId = "abc123",
                        title = "Midnight City",
                        artist = "M83",
                        artworkUrl = "https://example.com/cover.jpg"
                    )
                ),
                index = 0
            )
        )
        val resolved = WallpaperHelper.resolveCurrentOrSavedArtwork(app)
        assertEquals("https://example.com/cover.jpg", resolved.artworkUrl)
        assertEquals("Midnight City", resolved.trackTitle)

        val rendered = WallpaperHelper.renderWallpaperBitmap(
            context = app,
            artworkUrl = null,
            seed = 77,
            targetWidth = 540,
            targetHeight = 960
        )
        assertEquals(540, rendered.width)
        assertEquals(960, rendered.height)
        rendered.recycle()

        val activity = Robolectric.buildActivity(Activity::class.java).get()
        val wrapped = ContextWrapper(ContextWrapper(activity))
        assertSame(activity, wrapped.findActivity())
    }
}
