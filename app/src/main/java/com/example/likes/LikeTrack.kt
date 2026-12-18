package com.example.likes

import android.app.Application
import com.example.data.model.TrackItem
import com.example.data.sync.YtLibrarySync
import com.example.data.sync.YtSyncQueue
import com.example.player.PulseServices
import com.example.player.runCatchingCancellable
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The one place a like is toggled: used by the app screens and the notification. */
object LikeTrack {
    private val mutex = Mutex()
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Returns false if the like could not be saved. [onSyncFailed] runs if YouTube sync could not be queued. */
    suspend fun toggle(app: Application, track: TrackItem, onSyncFailed: () -> Unit = {}): Boolean = mutex.withLock {
        val liked = runCatchingCancellable { PulseServices.repository(app).toggleLike(track) }
            .getOrElse { return@withLock false }
        runCatchingCancellable {
            val settings = PulseServices.preferences(app).userSettings.first()
            if (liked && settings.cacheLikedSongs) {
                background.launch { runCatchingCancellable { PulseServices.playerController(app).cacheForOffline(track) } }
            }
            if (YtLibrarySync.enabled(app, settings)) {
                runCatchingCancellable { YtSyncQueue.enqueueLike(app, track.videoId, liked) }
                    .onFailure { onSyncFailed() }
            }
        }
        com.example.widget.MixtapeWidgetProvider.updateAll(app)
        true
    }
}
