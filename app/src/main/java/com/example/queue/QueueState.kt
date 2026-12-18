package com.example.queue

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

enum class RepeatMode {
    OFF,
    ONE,
    ALL
}

@Immutable
@Serializable
data class QueueState(
    val items: List<QueueItem> = emptyList(),
    val currentIndex: Int = -1,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val shuffleEnabled: Boolean = false,
    val shuffleOrder: List<Int> = emptyList(),
    val originalOrder: List<Int> = emptyList()
) {
    val currentItem: QueueItem?
        get() = items.getOrNull(currentIndex)

    val hasNext: Boolean
        get() = when {
            items.isEmpty() -> false
            repeatMode == RepeatMode.ALL || repeatMode == RepeatMode.ONE -> true
            shuffleEnabled && shuffleOrder.isNotEmpty() -> {
                val currentShufflePos = shuffleOrder.indexOf(currentIndex)
                currentShufflePos != -1 && currentShufflePos < shuffleOrder.lastIndex
            }
            else -> currentIndex in 0 until items.lastIndex
        }

    val hasPrevious: Boolean
        get() = when {
            items.isEmpty() -> false
            repeatMode == RepeatMode.ALL || repeatMode == RepeatMode.ONE -> true
            shuffleEnabled && shuffleOrder.isNotEmpty() -> {
                val currentShufflePos = shuffleOrder.indexOf(currentIndex)
                currentShufflePos > 0
            }
            else -> currentIndex > 0
        }
}
