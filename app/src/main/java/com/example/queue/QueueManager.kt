package com.example.queue

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.example.player.PulsePlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Orchestrates QueueRepository <-> ExoPlayer / PulsePlayerController.
 * Ensures the queue, playback positions, headset controls, and end-of-queue
 * repeat modes remain in sync.
 */
class QueueManager(
    private val repository: QueueRepository,
    private val playerController: PulsePlayerController
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // NOTE: this class used to watch the saved queue and call playTrack() whenever its "current" item differed from the
    // player's. That caused two bugs: (1) the restored queue started playing by itself every time the app opened, and
    // (2) after skipping, the saved queue was stale, so any later queue change (add / remove / reorder) forced the player
    // back to an older song. The PLAYER is the single source of truth; the saved queue never starts playback.

    fun playCurrent() {
        val current = repository.queueState.value.currentItem
        if (current != null) {
            val trackList = repository.queueState.value.items.map { it.toTrackItem() }
            playerController.playTrack(current.toTrackItem(), trackList)
        }
    }

    fun pause() {
        playerController.togglePlayPause()
    }

    fun seekTo(positionMs: Long) {
        playerController.seekTo(positionMs)
    }

    fun skipNext() {
        scope.launch {
            val next = repository.skipToNext()
            if (next != null) {
                val trackList = repository.queueState.value.items.map { it.toTrackItem() }
                playerController.playTrack(next.toTrackItem(), trackList)
            } else {
                playerController.pause()
            }
        }
    }

    fun skipPrevious() {
        scope.launch {
            val prev = repository.skipToPrevious()
            if (prev != null) {
                val trackList = repository.queueState.value.items.map { it.toTrackItem() }
                playerController.playTrack(prev.toTrackItem(), trackList)
            }
        }
    }

    fun skipToIndex(index: Int) {
        scope.launch {
            val target = repository.skipToIndex(index)
            if (target != null) {
                val trackList = repository.queueState.value.items.map { it.toTrackItem() }
                playerController.playTrack(target.toTrackItem(), trackList)
            }
        }
    }

    /**
     * Called by ExoPlayer's listener when track transition happens (headset, lockscreen, notification).
     */
    fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val mediaId = mediaItem?.mediaId ?: return
        val currentQueue = repository.queueState.value.items
        val index = currentQueue.indexOfFirst { it.trackId == mediaId }
        if (index != -1 && index != repository.queueState.value.currentIndex) {
            scope.launch {
                repository.skipToIndex(index)
            }
        }
    }
}
