package com.example.data.playlist

import com.example.data.model.TrackItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    private fun newStore(): PlaylistStore {
        val tempDir = File(System.getProperty("java.io.tmpdir") ?: ".", "playlist_store_test_" + System.nanoTime())
            .apply { mkdirs() }
        val ctx = object : android.content.ContextWrapper(null) {
            override fun getApplicationContext(): android.content.Context = this
            override fun getFilesDir(): File = tempDir
        }
        return PlaylistStore(ctx)
    }

    private fun track(id: String) = TrackItem(videoId = id, title = "T $id", artist = "A")

    private fun imported(title: String, sourceId: String, vararg ids: String, source: String = "YouTube Music") =
        ImportedPlaylistResult(title = title, tracks = ids.map(::track), source = source, sourceId = sourceId)

    @Test fun importingTheSamePlaylistAgainUpdatesItInPlaceEvenIfItWasRenamed() = runBlocking {
        val store = newStore()
        val first = store.saveImport(imported("Old name", "PL1", "v1", "v2"))
        val second = store.saveImport(imported("New name", "PL1", "v1", "v2", "v3"))
        assertFalse(first.refreshed)
        assertTrue(second.refreshed)
        assertEquals(first.playlist.id, second.playlist.id)
        assertEquals(first.playlist.createdAt, second.playlist.createdAt)
        assertEquals(1, store.playlists.value.size)
        assertEquals(3, store.playlists.value.single().tracks.size)
        assertEquals("New name", store.playlists.value.single().title)
    }

    @Test fun twoDifferentPlaylistsWithTheSameTitleAreBothKept() = runBlocking {
        val store = newStore()
        store.saveImport(imported("Road trip", "A", "v1", source = "Spotify"))
        store.saveImport(imported("Road trip", "B", "v2", source = "Spotify"))
        assertEquals(2, store.playlists.value.size)
    }

    @Test fun aSongThatAppearsTwiceInAnImportIsSavedOnce() = runBlocking {
        val store = newStore()
        store.saveImport(imported("Mix", "PL1", "v1", "v1", "v2"))
        assertEquals(listOf("v1", "v2"), store.playlists.value.single().tracks.map { it.videoId })
    }

    @Test fun restoringTheSameBackupTwiceAddsNothingTheSecondTime() = runBlocking {
        val source = newStore()
        val made = source.create("Gym", tracks = listOf(track("v1"), track("v2")))
        val backup = source.get(made.id)!!

        val target = newStore()
        assertTrue(target.restore(backup))
        assertFalse(target.restore(backup))
        assertEquals(1, target.playlists.value.size)
        assertEquals(made.id, target.playlists.value.single().id)
    }

    @Test fun aCopyRestoredByAnOlderVersionUnderANewIdIsNotAddedAgain() = runBlocking {
        val store = newStore()
        store.create("Gym", tracks = listOf(track("v1"), track("v2")))
        val fromBackup = store.playlists.value.single().copy(id = "id-from-the-backup")
        assertFalse(store.restore(fromBackup))
        assertEquals(1, store.playlists.value.size)
    }
}
