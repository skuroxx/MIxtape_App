package com.example.queue

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class QueueRepositoryTest {

    private lateinit var persistence: QueuePersistence
    private lateinit var repository: QueueRepository

    private val trackA = QueueItem(id = "1", trackId = "vidA", title = "Song A", artist = "Artist A")
    private val trackB = QueueItem(id = "2", trackId = "vidB", title = "Song B", artist = "Artist B")
    private val trackC = QueueItem(id = "3", trackId = "vidC", title = "Song C", artist = "Artist C")
    private val trackD = QueueItem(id = "4", trackId = "vidD", title = "Song D", artist = "Artist D")

    @Before
    fun setup() {
        val testDir = java.io.File(System.getProperty("java.io.tmpdir") ?: ".", "test_queue_" + System.nanoTime()).apply { mkdirs() }
        val mockContext = object : android.content.ContextWrapper(null) {
            override fun getFilesDir(): java.io.File = testDir
        }
        persistence = QueuePersistence(mockContext)
        repository = QueueRepository(mockContext, persistence)
    }

    @Test
    fun setQueueInitializesItemsAndIndex() = runBlocking {
        repository.setQueue(listOf(trackA, trackB, trackC), startIndex = 1)
        val state = repository.queueState.value

        assertEquals(3, state.items.size)
        assertEquals(1, state.currentIndex)
        assertEquals("vidB", state.currentItem?.trackId)
    }

    @Test
    fun addNextInsertsAtCurrentIndexPlusOne() = runBlocking {
        repository.setQueue(listOf(trackA, trackB, trackC), startIndex = 0)
        repository.addNext(trackD)
        val state = repository.queueState.value

        assertEquals(4, state.items.size)
        // trackD must be inserted at index 1 (right after currentIndex 0)
        assertEquals("vidD", state.items[1].trackId)
        assertEquals("vidA", state.items[0].trackId)
        assertEquals("vidB", state.items[2].trackId)
        assertEquals("vidC", state.items[3].trackId)
    }

    @Test
    fun addToEndAppendsToEnd() = runBlocking {
        repository.setQueue(listOf(trackA, trackB), startIndex = 0)
        repository.addToEnd(trackC)
        val state = repository.queueState.value

        assertEquals(3, state.items.size)
        assertEquals("vidC", state.items.last().trackId)
    }

    @Test
    fun removeCurrentItemAdvancesSeamlessly() = runBlocking {
        repository.setQueue(listOf(trackA, trackB, trackC), startIndex = 1) // currently playing B
        repository.removeAt(1) // remove B
        val state = repository.queueState.value

        assertEquals(2, state.items.size)
        assertEquals(1, state.currentIndex)
        // Advanced seamlessly to C
        assertEquals("vidC", state.currentItem?.trackId)
    }

    @Test
    fun moveReordersAndAdjustsCurrentIndex() = runBlocking {
        repository.setQueue(listOf(trackA, trackB, trackC), startIndex = 0) // playing A at 0
        repository.move(from = 0, to = 2) // move A to end
        val state = repository.queueState.value

        assertEquals("vidB", state.items[0].trackId)
        assertEquals("vidC", state.items[1].trackId)
        assertEquals("vidA", state.items[2].trackId)
        assertEquals(2, state.currentIndex) // currentIndex follows A
    }

    @Test
    fun shufflePreservesCurrentlyPlayingItem() = runBlocking {
        repository.setQueue(listOf(trackA, trackB, trackC, trackD), startIndex = 2) // playing C
        repository.toggleShuffle()
        val state = repository.queueState.value

        assertTrue(state.shuffleEnabled)
        assertEquals(4, state.shuffleOrder.size)
        // The current playing index (2) must be the first item in the shuffle order
        assertEquals(2, state.shuffleOrder.first())
    }

    @Test
    fun repeatModesCycleAndAdvanceProperly() = runBlocking {
        repository.setQueue(listOf(trackA, trackB), startIndex = 1) // playing last item

        // Repeat OFF -> next should return null
        repository.setRepeatMode(RepeatMode.OFF)
        val nextOff = repository.skipToNext()
        assertEquals(null, nextOff)

        // Reset to last item and set Repeat ALL -> should loop to first item
        repository.skipToIndex(1)
        repository.setRepeatMode(RepeatMode.ALL)
        val nextAll = repository.skipToNext()
        assertEquals("vidA", nextAll?.trackId)

        // Set Repeat ONE -> should replay current item
        repository.setRepeatMode(RepeatMode.ONE)
        val nextOne = repository.skipToNext()
        assertEquals("vidA", nextOne?.trackId)
    }

    @Test
    fun clearWipesQueueAndResetsIndex() = runBlocking {
        repository.setQueue(listOf(trackA, trackB), startIndex = 0)
        repository.clear()
        val state = repository.queueState.value

        assertTrue(state.items.isEmpty())
        assertEquals(-1, state.currentIndex)
    }

    @Test
    fun addNextWhileShuffledShiftsShuffleOrderAndPlaysInsertedTrackNext() = runBlocking {
        repository.setQueue(listOf(trackA, trackB, trackC, trackD), startIndex = 1)
        repository.toggleShuffle()
        val extra = QueueItem(id = "5", trackId = "vidE", title = "Song E", artist = "Artist E")

        repository.addNext(extra)
        val afterAdd = repository.queueState.value

        assertTrue(afterAdd.shuffleEnabled)
        assertEquals(5, afterAdd.items.size)
        assertEquals("vidE", afterAdd.items[2].trackId)
        assertEquals(listOf(0, 1, 2, 3, 4), afterAdd.shuffleOrder.sorted())
        assertEquals(afterAdd.items.indices.toList(), afterAdd.originalOrder)

        val next = repository.skipToNext()
        assertEquals("vidE", next?.trackId)
    }

    @Test
    fun randomizedQueueOperationsMaintainOrderInvariants() = runBlocking {
        val rng = java.util.Random(1337L)
        var counter = 0
        fun nextItem() = QueueItem(
            id = "id_${counter++}",
            trackId = "vid_$counter",
            title = "Song $counter",
            artist = "Artist"
        )
        repository.setQueue(listOf(nextItem(), nextItem(), nextItem()), startIndex = 0)

        repeat(150) { step ->
            when (rng.nextInt(8)) {
                0 -> repository.addNext(nextItem())
                1 -> repository.addToEnd(nextItem())
                2 -> {
                    val sz = repository.queueState.value.items.size
                    if (sz > 0) repository.removeAt(rng.nextInt(sz))
                }
                3 -> {
                    val sz = repository.queueState.value.items.size
                    if (sz >= 2) repository.move(rng.nextInt(sz), rng.nextInt(sz))
                }
                4 -> repository.toggleShuffle()
                5 -> repository.setRepeatMode(RepeatMode.entries[rng.nextInt(RepeatMode.entries.size)])
                6 -> repository.skipToNext(autoClearPlayed = rng.nextBoolean())
                7 -> repository.skipToPrevious()
            }
            val st = repository.queueState.value
            if (st.items.isEmpty()) {
                assertEquals("step $step empty index", -1, st.currentIndex)
            } else {
                assertTrue("step $step valid originalOrder", st.originalOrder == st.items.indices.toList())
                if (st.shuffleEnabled) {
                    assertEquals(
                        "step $step shuffleOrder permutation",
                        st.items.indices.toList(),
                        st.shuffleOrder.sorted()
                    )
                }
            }
        }
    }
}
