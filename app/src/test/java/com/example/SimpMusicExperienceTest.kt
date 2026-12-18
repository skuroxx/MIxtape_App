package com.example

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.canvas.parseCookieHeaderPairs
import com.example.data.local.PreferencesRepository
import com.example.data.model.AppAuthMode
import com.example.data.model.ENTRY_EXPERIENCE_ANIMATED_ARTWORK
import com.example.data.model.ENTRY_EXPERIENCE_CANVAS_LOGIN
import com.example.data.model.resolveAppAuthMode
import com.example.ui.components.APPLE_MESH_GRID
import com.example.ui.components.APPLE_MESH_TEX
import com.example.ui.components.appleMeshSmoothstep
import com.example.ui.components.buildAppleMusicMeshData
import com.example.ui.components.fadeEdgeStops
import com.example.ui.components.rotatedBelowSeam
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SimpMusicExperienceTest {

    @Test
    fun resolveAppAuthMode_neverFakesAuthenticationForGuests() {
        assertEquals(
            AppAuthMode.UNDECIDED,
            resolveAppAuthMode(hasCompletedOnboarding = false, isGuestMode = false, spotifyLoggedIn = false)
        )
        assertEquals(
            AppAuthMode.GUEST,
            resolveAppAuthMode(hasCompletedOnboarding = true, isGuestMode = true, spotifyLoggedIn = false)
        )
        assertEquals(
            AppAuthMode.AUTHENTICATED,
            resolveAppAuthMode(hasCompletedOnboarding = true, isGuestMode = false, spotifyLoggedIn = true)
        )
        assertEquals(
            AppAuthMode.AUTHENTICATED,
            resolveAppAuthMode(hasCompletedOnboarding = false, isGuestMode = true, spotifyLoggedIn = true)
        )
    }

    @Test
    fun guestModeAndEntryExperience_persistAcrossRepositoryInstances() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo1 = PreferencesRepository(context)
        repo1.updateSettings {
            it.copy(
                userName = "Guest",
                hasCompletedOnboarding = true,
                isGuestMode = true,
                suppressLoginPrompt = true,
                preferredEntryExperience = ENTRY_EXPERIENCE_ANIMATED_ARTWORK
            )
        }

        // Simulate reading from a fresh instance after restart
        val repo2 = PreferencesRepository(context)
        val loaded = repo2.userSettings.first()
        assertEquals("Guest", loaded.userName)
        assertTrue(loaded.hasCompletedOnboarding)
        assertTrue(loaded.isGuestMode)
        assertTrue(loaded.suppressLoginPrompt)
        assertEquals(ENTRY_EXPERIENCE_ANIMATED_ARTWORK, loaded.preferredEntryExperience)

        // Switching to authenticated Canvas mode updates persisted entry cleanly
        repo2.updateSettings {
            it.copy(
                isGuestMode = false,
                preferredEntryExperience = ENTRY_EXPERIENCE_CANVAS_LOGIN
            )
        }
        val switched = PreferencesRepository(context).userSettings.first()
        assertFalse(switched.isGuestMode)
        assertEquals(ENTRY_EXPERIENCE_CANVAS_LOGIN, switched.preferredEntryExperience)
    }

    @Test
    fun parseCookieHeaderPairs_extractsSpDcWithoutDuplicates() {
        val raw = "sp_t=abc123; sp_dc=AQBValidCookieValue1234567890123456789012345; sp_dc=ignored; sp_landing=xyz"
        val pairs = parseCookieHeaderPairs(raw)
        assertEquals(3, pairs.size)
        assertEquals("sp_t" to "abc123", pairs[0])
        assertEquals("sp_dc" to "AQBValidCookieValue1234567890123456789012345", pairs[1])
        assertEquals("sp_landing" to "xyz", pairs[2])
    }

    @Test
    fun appleMusicMesh_preservesSeamRowDeterministicallyAndSmoothsteps() {
        assertEquals(0f, appleMeshSmoothstep(-0.2f), 1e-5f)
        assertEquals(0.5f, appleMeshSmoothstep(0.5f), 1e-5f)
        assertEquals(1f, appleMeshSmoothstep(1.5f), 1e-5f)

        val grid = IntArray(APPLE_MESH_GRID * APPLE_MESH_GRID) { i -> 0xFF000000.toInt() or (i * 7) }
        val rotated1 = rotatedBelowSeam(grid, APPLE_MESH_GRID, APPLE_MESH_GRID, seed = 42)
        val rotated2 = rotatedBelowSeam(grid, APPLE_MESH_GRID, APPLE_MESH_GRID, seed = 42)
        assertArrayEquals(rotated1, rotated2)
        // Row 0 (seam directly touching artwork bottom) must remain untouched
        for (x in 0 until APPLE_MESH_GRID) {
            assertEquals(grid[x], rotated1[x])
        }

        // Solid white artwork gives luminance ~1.0 and 32x32 mesh pixels
        val whitePixels = IntArray(24 * 24) { 0xFFFFFFFF.toInt() }
        val meshData = buildAppleMusicMeshData(whitePixels, 24, 24, seed = 99)
        assertNotNull(meshData)
        assertEquals(APPLE_MESH_TEX * APPLE_MESH_TEX, meshData!!.imagePixels.size)
        assertEquals(APPLE_MESH_TEX, meshData.topEdgePixels.size)
        assertEquals(1f, meshData.topLuminance, 0.01f)

        val stops = fadeEdgeStops(topStop = 0.1f, bottomStop = 0.6f)
        assertEquals(0f, stops.first().first, 1e-4f)
        assertEquals(0f, stops.first().second.alpha, 1e-4f)
        assertEquals(Color.Black.copy(alpha = 0f), stops.last().second)
    }
}
