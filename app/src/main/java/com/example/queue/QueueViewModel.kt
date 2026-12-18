package com.example.queue

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class QueueItemUi(
    val id: String,
    val trackId: String,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val durationFormatted: String,
    val isPlaying: Boolean
)

@Immutable
data class QueueUiState(
    val items: List<QueueItemUi> = emptyList(),
    val currentIndex: Int = -1,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val shuffleEnabled: Boolean = false,
    val totalTracksCount: Int = 0
)

class QueueViewModel(
    private val repository: QueueRepository,
    private val queueManager: QueueManager? = null
) : ViewModel() {

    val uiState: StateFlow<QueueUiState> = repository.queueState
        .map { state ->
            val uiItems = state.items.mapIndexed { index, item ->
                QueueItemUi(
                    id = item.id,
                    trackId = item.trackId,
                    title = item.title,
                    artist = item.artist,
                    artworkUrl = item.artworkUrl,
                    durationFormatted = formatDuration(item.durationMs),
                    isPlaying = index == state.currentIndex
                )
            }
            QueueUiState(
                items = uiItems,
                currentIndex = state.currentIndex,
                repeatMode = state.repeatMode,
                shuffleEnabled = state.shuffleEnabled,
                totalTracksCount = state.items.size
            )
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            QueueUiState()
        )

    fun onShuffleToggle() {
        viewModelScope.launch {
            repository.toggleShuffle()
        }
    }

    fun onRepeatCycle() {
        viewModelScope.launch {
            val nextMode = when (repository.queueState.value.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            repository.setRepeatMode(nextMode)
        }
    }

    fun onItemClick(index: Int) {
        if (queueManager != null) {
            queueManager.skipToIndex(index)
        } else {
            viewModelScope.launch {
                repository.skipToIndex(index)
            }
        }
    }

    fun onItemDismiss(index: Int) {
        viewModelScope.launch {
            repository.removeAt(index)
        }
    }

    fun onItemMove(from: Int, to: Int) {
        viewModelScope.launch {
            repository.move(from, to)
        }
    }

    fun onClearQueue() {
        viewModelScope.launch {
            repository.clear()
        }
    }

    companion object {
        fun formatDuration(ms: Long): String {
            if (ms <= 0L) return "--:--"
            val totalSeconds = ms / 1000L
            val minutes = totalSeconds / 60
            val seconds = totalSeconds % 60
            return "%d:%02d".format(minutes, seconds)
        }
    }
}
