package com.example.queue

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Single source of truth for the Mixtape playback queue.
 * Implements strict playback invariants:
 * - Play Next inserts at currentIndex + 1
 * - Shuffle preserves the currently playing item
 * - Removing the playing item advances seamlessly
 * - State survives process death and restores paused
 */
class QueueRepository(
    context: Context,
    private val persistence: QueuePersistence = QueuePersistence(context)
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()

    private val _queueState = MutableStateFlow(QueueState())
    val queueState: StateFlow<QueueState> = _queueState.asStateFlow()

    init {
        scope.launch {
            val restored = persistence.loadQueue()
            if (restored != null && restored.items.isNotEmpty()) {
                _queueState.value = restored
            }
        }
    }

    suspend fun setQueue(items: List<QueueItem>, startIndex: Int = 0) = mutex.withLock {
        val safeIndex = if (items.isEmpty()) -1 else startIndex.coerceIn(0, items.lastIndex)
        val originalOrder = items.indices.toList()
        val shuffleOrder = if (_queueState.value.shuffleEnabled && items.size > 1) {
            buildShuffleOrder(items.size, safeIndex)
        } else {
            emptyList()
        }

        val newState = _queueState.value.copy(
            items = items,
            currentIndex = safeIndex,
            originalOrder = originalOrder,
            shuffleOrder = shuffleOrder
        )
        _queueState.value = newState
        persistence.saveQueue(newState)
    }

    suspend fun addNext(item: QueueItem) = mutex.withLock {
        val current = _queueState.value
        val items = current.items.toMutableList()
        val insertIndex = if (current.currentIndex in items.indices) {
            current.currentIndex + 1
        } else {
            items.size
        }
        items.add(insertIndex, item)

        val newCurrentIndex = if (current.currentIndex == -1 && items.isNotEmpty()) 0 else current.currentIndex

        // Recompute orders
        val original = items.indices.toList()
        val shuffle = if (current.shuffleEnabled) {
            val shifted = current.shuffleOrder.map { idx -> if (idx >= insertIndex) idx + 1 else idx }.toMutableList()
            val curShufflePos = shifted.indexOf(newCurrentIndex)
            if (curShufflePos >= 0) {
                shifted.add(curShufflePos + 1, insertIndex)
            } else {
                shifted.add(insertIndex)
            }
            shifted
        } else emptyList()

        val newState = current.copy(
            items = items,
            currentIndex = newCurrentIndex,
            originalOrder = original,
            shuffleOrder = shuffle
        )
        _queueState.value = newState
        persistence.saveQueue(newState)
    }

    suspend fun addToEnd(item: QueueItem) = mutex.withLock {
        val current = _queueState.value
        val items = current.items + item
        val newCurrentIndex = if (current.currentIndex == -1) 0 else current.currentIndex

        val original = items.indices.toList()
        val shuffle = if (current.shuffleEnabled) {
            current.shuffleOrder + (items.size - 1)
        } else emptyList()

        val newState = current.copy(
            items = items,
            currentIndex = newCurrentIndex,
            originalOrder = original,
            shuffleOrder = shuffle
        )
        _queueState.value = newState
        persistence.saveQueue(newState)
    }

    suspend fun removeAt(index: Int) = mutex.withLock {
        val current = _queueState.value
        if (index !in current.items.indices) return@withLock

        val items = current.items.toMutableList()
        items.removeAt(index)

        val newCurrentIndex = when {
            items.isEmpty() -> -1
            index < current.currentIndex -> current.currentIndex - 1
            index == current.currentIndex -> {
                // Advance seamlessly to next, or clamp to lastIndex if last item was removed
                if (index <= items.lastIndex) index else items.lastIndex
            }
            else -> current.currentIndex
        }

        val original = items.indices.toList()
        val shuffle = if (current.shuffleEnabled && items.isNotEmpty()) {
            buildShuffleOrder(items.size, newCurrentIndex)
        } else emptyList()

        val newState = current.copy(
            items = items,
            currentIndex = newCurrentIndex,
            originalOrder = original,
            shuffleOrder = shuffle
        )
        _queueState.value = newState
        if (items.isEmpty()) {
            persistence.clearQueue()
        } else {
            persistence.saveQueue(newState)
        }
    }

    suspend fun move(from: Int, to: Int) = mutex.withLock {
        val current = _queueState.value
        if (from !in current.items.indices || to !in current.items.indices || from == to) return@withLock

        val items = current.items.toMutableList()
        val moved = items.removeAt(from)
        items.add(to, moved)

        // Adjust currentIndex
        val newCurrentIndex = when (current.currentIndex) {
            from -> to
            in (from + 1)..to -> current.currentIndex - 1
            in to until from -> current.currentIndex + 1
            else -> current.currentIndex
        }

        val original = items.indices.toList()
        val shuffle = if (current.shuffleEnabled) {
            buildShuffleOrder(items.size, newCurrentIndex)
        } else emptyList()

        val newState = current.copy(
            items = items,
            currentIndex = newCurrentIndex,
            originalOrder = original,
            shuffleOrder = shuffle
        )
        _queueState.value = newState
        persistence.saveQueue(newState)
    }

    suspend fun clear() = mutex.withLock {
        val newState = _queueState.value.copy(
            items = emptyList(),
            currentIndex = -1,
            shuffleOrder = emptyList(),
            originalOrder = emptyList()
        )
        _queueState.value = newState
        persistence.clearQueue()
    }

    suspend fun skipToNext(autoClearPlayed: Boolean = false): QueueItem? = mutex.withLock {
        val current = _queueState.value
        if (current.items.isEmpty()) return@withLock null

        if (current.repeatMode == RepeatMode.ONE) {
            return@withLock current.currentItem
        }

        if (autoClearPlayed && current.currentIndex in current.items.indices && current.items.size > 1) {
            val updated = current.items.toMutableList()
            updated.removeAt(current.currentIndex)
            val newIdx = current.currentIndex.coerceAtMost(updated.lastIndex)
            val original = updated.indices.toList()
            val shuffle = if (current.shuffleEnabled) buildShuffleOrder(updated.size, newIdx) else emptyList()
            val newState = current.copy(
                items = updated,
                currentIndex = newIdx,
                originalOrder = original,
                shuffleOrder = shuffle
            )
            _queueState.value = newState
            persistence.saveQueue(newState)
            return@withLock updated.getOrNull(newIdx)
        }

        val nextIndex: Int = if (current.shuffleEnabled && current.shuffleOrder.isNotEmpty()) {
            val pos = current.shuffleOrder.indexOf(current.currentIndex)
            if (pos != -1 && pos + 1 < current.shuffleOrder.size) {
                current.shuffleOrder[pos + 1]
            } else if (current.repeatMode == RepeatMode.ALL) {
                current.shuffleOrder.first()
            } else {
                -1
            }
        } else {
            if (current.currentIndex + 1 < current.items.size) {
                current.currentIndex + 1
            } else if (current.repeatMode == RepeatMode.ALL) {
                0
            } else {
                -1
            }
        }

        val newState = current.copy(currentIndex = nextIndex)
        _queueState.value = newState
        persistence.saveQueue(newState)
        return@withLock current.items.getOrNull(nextIndex)
    }

    suspend fun skipToPrevious(): QueueItem? = mutex.withLock {
        val current = _queueState.value
        if (current.items.isEmpty()) return@withLock null

        if (current.repeatMode == RepeatMode.ONE) {
            return@withLock current.currentItem
        }

        val prevIndex: Int = if (current.shuffleEnabled && current.shuffleOrder.isNotEmpty()) {
            val pos = current.shuffleOrder.indexOf(current.currentIndex)
            if (pos > 0) {
                current.shuffleOrder[pos - 1]
            } else if (current.repeatMode == RepeatMode.ALL) {
                current.shuffleOrder.last()
            } else {
                0
            }
        } else {
            if (current.currentIndex > 0) {
                current.currentIndex - 1
            } else if (current.repeatMode == RepeatMode.ALL) {
                current.items.lastIndex
            } else {
                0
            }
        }

        val newState = current.copy(currentIndex = prevIndex)
        _queueState.value = newState
        persistence.saveQueue(newState)
        return@withLock current.items.getOrNull(prevIndex)
    }

    suspend fun skipToIndex(index: Int): QueueItem? = mutex.withLock {
        val current = _queueState.value
        if (index !in current.items.indices) return@withLock null

        val newState = current.copy(currentIndex = index)
        _queueState.value = newState
        persistence.saveQueue(newState)
        return@withLock current.items.getOrNull(index)
    }

    suspend fun toggleShuffle() = mutex.withLock {
        val current = _queueState.value
        val enabling = !current.shuffleEnabled

        val shuffleOrder = if (enabling && current.items.size > 1) {
            buildShuffleOrder(current.items.size, current.currentIndex)
        } else {
            emptyList()
        }

        val newState = current.copy(
            shuffleEnabled = enabling,
            shuffleOrder = shuffleOrder
        )
        _queueState.value = newState
        persistence.saveQueue(newState)
    }

    suspend fun setRepeatMode(mode: RepeatMode) = mutex.withLock {
        val newState = _queueState.value.copy(repeatMode = mode)
        _queueState.value = newState
        persistence.saveQueue(newState)
    }

    private fun buildShuffleOrder(size: Int, keepCurrent: Int): List<Int> {
        val indices = (0 until size).filter { it != keepCurrent }.shuffled()
        return if (keepCurrent in 0 until size) {
            listOf(keepCurrent) + indices
        } else {
            (0 until size).shuffled()
        }
    }
}
