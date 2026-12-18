package com.example.data.playlist

import com.example.data.model.TrackItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class PlaylistStoreTest {

    @Test fun concurrentPlaylistWritesPersistNewestSnapshotWithoutLeftoverTmp() = runBlocking {
        val tempDir = File(System.getProperty("java.io.tmpdir") ?: ".", "playlist_store_test_" + System.nanoTime())
            .apply { mkdirs() }
        val mockContext = object : android.content.ContextWrapper(null) {
            override fun getApplicationContext(): android.content.Context = this
            override fun getFilesDir(): File = tempDir
        }
        val store = PlaylistStore(mockContext)
        val created = store.create("Audit Mix")

        (1..12).map { i ->
            async(Dispatchers.Default) {
                store.addTrack(
                    created.id,
                    TrackItem(
                        videoId = "v_$i",
                        title = "Track $i",
                        artist = "Artist $i"
                    )
                )
            }
        }.awaitAll()

        val reloaded = PlaylistStore(mockContext)
        assertEquals(12, reloaded.get(created.id)?.tracks?.size)
        assertFalse(File(tempDir, "saved_playlists.json.tmp").exists())
    }

    @Test fun unreadablePlaylistFileIsBackedUpBeforeItIsReplaced() = runBlocking {
        val tempDir = File(System.getProperty("java.io.tmpdir") ?: ".", "playlist_store_test_" + System.nanoTime())
            .apply { mkdirs() }
        File(tempDir, "saved_playlists.json").writeText("{ not json")
        val ctx = object : android.content.ContextWrapper(null) {
            override fun getApplicationContext(): android.content.Context = this
            override fun getFilesDir(): File = tempDir
        }
        val store = PlaylistStore(ctx)
        assertFalse(store.loadedOk)
        store.create("Fresh")
        assertEquals("{ not json", File(tempDir, "saved_playlists.json.unreadable").readText())
    }

    @Test fun deletingLastPlaylistWhileOtherWritesAreInFlightStaysDeleted() = runBlocking {
        val tempDir = File(System.getProperty("java.io.tmpdir") ?: ".", "playlist_store_test_" + System.nanoTime())
            .apply { mkdirs() }
        val ctx = object : android.content.ContextWrapper(null) {
            override fun getApplicationContext(): android.content.Context = this
            override fun getFilesDir(): File = tempDir
        }
        val store = PlaylistStore(ctx)
        val created = store.create("Doomed")

        listOf(
            async(Dispatchers.Default) { store.addTrack(created.id, TrackItem(videoId = "v", title = "T", artist = "A")) },
            async(Dispatchers.Default) { store.delete(created.id) },
        ).awaitAll()

        assertEquals(0, PlaylistStore(ctx).playlists.value.size)
    }
}
