package com.example.canvas

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Motion artwork used to go silently dark: an expired Apple token (HTTP 401) was reported as "no video for this song",
 * and the resolver cached that "none" for 12 hours. These tests pin the new behaviour.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CanvasProviderFailureTest {
    private val query = CanvasQuery("Blinding Lights", "The Weeknd", "After Hours", 200)

    private fun http(code: Int, body: String = "{}") = OkHttpClient.Builder().addInterceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("fake")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()

    @Test fun appleExpiredTokenIsAFailureNotNoVideo() = runBlocking {
        assertTrue(AppleMusicCanvasProvider(http(401), { "custom-token" }, { "us" }).fetch(query).isFailure)
    }

    @Test fun appleRateLimitAndOutageAreFailures() = runBlocking {
        assertTrue(AppleMusicCanvasProvider(http(429), { "custom-token" }, { "us" }).fetch(query).isFailure)
        assertTrue(AppleMusicCanvasProvider(http(503), { "custom-token" }, { "us" }).fetch(query).isFailure)
    }

    @Test fun appleNotInTheCatalogueStillMeansNoVideo() = runBlocking {
        val result = AppleMusicCanvasProvider(http(404), { "custom-token" }, { "us" }).fetch(query)
        assertTrue(result.isSuccess)
        assertNull(result.getOrNull())
    }

    @Test fun m8tecServerErrorIsAFailureButNotFoundIsNoVideo() = runBlocking {
        assertTrue(AppleMusicM8tecCanvasProvider(http(503)).fetch(query).isFailure)
        val notFound = AppleMusicM8tecCanvasProvider(http(404)).fetch(query)
        assertTrue(notFound.isSuccess)
        assertNull(notFound.getOrNull())
    }

    @Test fun httpReplyClassifiesTransientFailures() {
        fun reply(code: Int) = HttpReply(code, ByteArray(0), null)
        listOf(401, 403, 408, 429, 500, 503).forEach { assertTrue("$it", reply(it).transientFailure) }
        listOf(200, 204, 400, 404).forEach { assertFalse("$it", reply(it).transientFailure) }
    }

    @Test fun oldNoneAnswersFromBrokenProvidersAreIgnoredButNewOnesStay() = runBlocking {
        val tempDir = java.io.File(System.getProperty("java.io.tmpdir") ?: ".", "canvas_miss_test_" + System.nanoTime()).apply { mkdirs() }
        val ctx = object : android.content.ContextWrapper(null) {
            override fun getApplicationContext(): android.content.Context = this
            override fun getCacheDir(): java.io.File = tempDir
        }
        val map = HashMap<String, com.example.data.local.CanvasCacheEntity>()
        val dao = object : com.example.data.local.CanvasCacheDao {
            override suspend fun get(key: String) = map[key]
            override suspend fun put(entity: com.example.data.local.CanvasCacheEntity) { map[entity.cacheKey] = entity }
            override suspend fun delete(key: String) { map.remove(key) }
            override suspend fun clear() { map.clear() }
            override suspend fun dropMisses() = Unit
            override suspend fun dropSource(source: String) = Unit
            override suspend fun markStaleExcept(keepSource: String) = Unit
            override suspend fun trim(keep: Int) = Unit
        }
        val before = 1_796_000_000_000L      // before the provider fixes
        val after = 1_796_600_000_000L       // after them
        map["old"] = com.example.data.local.CanvasCacheEntity("old", null, 0f, null, before)
        map["new"] = com.example.data.local.CanvasCacheEntity("new", null, 0f, null, after)
        // one hour later: both are well inside the 12 h lifetime of a "none" answer
        val cacheOld = CanvasCache(context = ctx, dao = dao) { before + 3_600_000L }
        assertNull("a none from before the fix must be re-checked", cacheOld.get("old"))
        val cacheNew = CanvasCache(context = ctx, dao = dao) { after + 3_600_000L }
        assertEquals(CachedCanvas.Miss, cacheNew.get("new"))
    }

    @Test fun forgetDropsARememberedVideo() = runBlocking {
        val tempDir = java.io.File(System.getProperty("java.io.tmpdir") ?: ".", "canvas_forget_test_" + System.nanoTime()).apply { mkdirs() }
        val ctx = object : android.content.ContextWrapper(null) {
            override fun getApplicationContext(): android.content.Context = this
            override fun getCacheDir(): java.io.File = tempDir
        }
        val map = HashMap<String, com.example.data.local.CanvasCacheEntity>()
        val dao = object : com.example.data.local.CanvasCacheDao {
            override suspend fun get(key: String) = map[key]
            override suspend fun put(entity: com.example.data.local.CanvasCacheEntity) { map[entity.cacheKey] = entity }
            override suspend fun delete(key: String) { map.remove(key) }
            override suspend fun clear() { map.clear() }
            override suspend fun dropMisses() = Unit
            override suspend fun dropSource(source: String) = Unit
            override suspend fun markStaleExcept(keepSource: String) = Unit
            override suspend fun trim(keep: Int) = Unit
        }
        val cache = CanvasCache(context = ctx, dao = dao)
        val resolver = CanvasArtworkResolver(emptyList(), cache)
        cache.put(MetadataNormalizer.key(query), CanvasArtwork("https://cdn.example.com/bad.mp4", 0.5625f, "spotify"))
        assertNotNull(cache.get(MetadataNormalizer.key(query)))
        resolver.forget(query)
        assertNull(cache.get(MetadataNormalizer.key(query)))
    }
}
