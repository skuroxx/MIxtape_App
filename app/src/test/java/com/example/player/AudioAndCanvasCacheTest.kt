package com.example.player

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.canvas.CanvasMediaCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AudioAndCanvasCacheTest {

    @Test
    fun canvasVideoCache_isIsolatedFromAudioCacheDirectoryAndBudget() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val canvasDir = CanvasMediaCache.resolveCacheDir(context.cacheDir, recovery = false)
        val audioDir = File(context.cacheDir, "audio_cache")

        assertNotEquals(audioDir.absolutePath, canvasDir.absolutePath)
        assertEquals(CanvasMediaCache.DIR_NAME, canvasDir.name)
        assertEquals(64L * 1024 * 1024, CanvasMediaCache.MAX_BYTES)
        assertTrue(CanvasMediaCache.sizeBytes(context) >= 0L)
        assertTrue(AudioCache.sizeBytes(context) >= 0L)

        // Clearing Canvas cache must succeed cleanly without touching AudioCache
        CanvasMediaCache.clear(context)
        AudioCache.clear(context)
    }

    @Test
    fun audioCache_keyForUriNormalizesGoogleVideoUrls() {
        val a = Uri.parse("https://rr1---sn-4g5e6nsz.googlevideo.com/videoplayback?id=abc123&itag=251&lmt=999&sig=one")
        val b = Uri.parse("https://rr9---sn-other.googlevideo.com/videoplayback?id=abc123&itag=251&lmt=999&sig=two")
        assertEquals("yt:abc123:251:999", AudioCache.keyForUri(a))
        assertEquals(AudioCache.keyForUri(a), AudioCache.keyForUri(b))

        // Explicit range URLs must stay distinct so partial ranges never alias
        val ranged = Uri.parse("https://rr1.googlevideo.com/videoplayback?id=abc123&itag=251&lmt=999&range=0-1000")
        assertNotEquals("yt:abc123:251:999", AudioCache.keyForUri(ranged))
    }
}
