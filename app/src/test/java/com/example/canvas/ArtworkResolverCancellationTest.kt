package com.example.canvas

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ArtworkResolverCancellationTest {

    @Test fun cancellingOwnerInHdArtworkResolverDoesNotHangSubsequentCallers() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val calls = AtomicInteger(0)
        val slowThenFastProvider = object : HdArtworkProvider {
            override val name = "test_hd"
            override suspend fun fetch(query: CanvasQuery, fallbackUrl: String): Result<String?> {
                val n = calls.incrementAndGet()
                if (n == 1) {
                    started.complete(Unit)
                    kotlinx.coroutines.delay(5_000L)
                }
                return Result.success("https://cdn.example.com/hd_$n.jpg")
            }
        }
        val cache = object : HdArtworkCache {
            override suspend fun get(key: String): CachedHdArtwork? = null
            override suspend fun put(key: String, url: String?) = Unit
        }
        val resolver = HdArtworkResolver(listOf(slowThenFastProvider), cache)
        val query = CanvasQuery("Song", "Artist", "Album")

        val ownerJob = async { resolver.resolve(query) }
        started.await()
        ownerJob.cancelAndJoin()

        val recovered = withTimeout(2_000L) { resolver.resolve(query) }.getOrNull()
        assertEquals("https://cdn.example.com/hd_2.jpg", recovered)
    }

    @Test fun cancellingOwnerInCanvasArtworkResolverDoesNotHangSubsequentCallers() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val calls = AtomicInteger(0)
        val provider = object : CanvasProvider {
            override val name = "test_canvas"
            override suspend fun fetch(query: CanvasQuery): Result<CanvasCandidate?> {
                val n = calls.incrementAndGet()
                if (n == 1) {
                    started.complete(Unit)
                    kotlinx.coroutines.delay(5_000L)
                }
                return Result.success(
                    CanvasCandidate(
                        artwork = CanvasArtwork("https://cdn.example.com/canvas_$n.mp4", 9f / 16f, "test"),
                        title = query.title,
                        artist = query.artist,
                        album = query.album
                    )
                )
            }
        }
        val tempDir = java.io.File(System.getProperty("java.io.tmpdir") ?: ".", "canvas_test_" + System.nanoTime())
            .apply { mkdirs() }
        val mockContext = object : android.content.ContextWrapper(null) {
            override fun getApplicationContext(): android.content.Context = this
            override fun getCacheDir(): java.io.File = tempDir
        }
        val fakeDao = object : com.example.data.local.CanvasCacheDao {
            private val map = HashMap<String, com.example.data.local.CanvasCacheEntity>()
            override suspend fun get(key: String) = map[key]
            override suspend fun put(entity: com.example.data.local.CanvasCacheEntity) { map[entity.cacheKey] = entity }
            override suspend fun delete(key: String) { map.remove(key) }
            override suspend fun clear() { map.clear() }
            override suspend fun dropMisses() = Unit
            override suspend fun dropSource(source: String) = Unit
            override suspend fun markStaleExcept(keepSource: String) = Unit
            override suspend fun trim(keep: Int) = Unit
        }
        val cache = CanvasCache(context = mockContext, dao = fakeDao)
        val resolver = CanvasArtworkResolver(listOf(provider), cache)
        val query = CanvasQuery("Song", "Artist", "Album")

        val ownerJob = async { resolver.resolve(query) }
        started.await()
        ownerJob.cancelAndJoin()

        val recovered = withTimeout(2_000L) { resolver.resolve(query) }.getOrNull()
        assertFalse(recovered == null)
        assertEquals("https://cdn.example.com/canvas_2.mp4", recovered?.videoUrl)
    }
}
