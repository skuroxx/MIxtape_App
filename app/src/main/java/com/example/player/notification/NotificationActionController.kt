package com.example.player.notification

import android.app.Application
import android.os.Bundle
import android.os.Process
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.example.player.PulseServices
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** Connects [NotificationActions] to the media session. The playback service needs nothing else about buttons. */
class NotificationActionController(private val app: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var buttons: List<CommandButton> = emptyList()

    @kotlin.OptIn(ExperimentalCoroutinesApi::class)
    fun attach(session: MediaSession) {
        PulseServices.controllerFlow
            .flatMapLatest { controller ->
                if (controller == null) {
                    flowOf(emptyList())
                } else {
                    val tracks = controller.playbackState.map { it.currentTrack }
                    combine(tracks, PulseServices.repository(app).observeLikedIds()) { track, liked ->
                        if (track == null) emptyList() else NotificationActions.all.map {
                            it.button(track, liked).setSessionCommand(SessionCommand(it.id, Bundle.EMPTY)).build()
                        }
                    }
                }
            }
            .distinctUntilChanged()
            .onEach {
                buttons = it
                session.setCustomLayout(it)
            }
            .launchIn(scope)
    }

    /**
     * The service is exported, so any app can connect. Only our own app, the media notification and
     * controllers Android trusts for media control (system UI and the like) get the extra buttons.
     */
    @OptIn(UnstableApi::class)
    private fun isAllowed(session: MediaSession, controller: MediaSession.ControllerInfo): Boolean =
        controller.uid == Process.myUid() ||
            session.isMediaNotificationController(controller) ||
            controller.isTrusted

    fun connectionResult(
        session: MediaSession,
        controller: MediaSession.ControllerInfo
    ): MediaSession.ConnectionResult {
        val allowed = isAllowed(session, controller)
        val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
        if (allowed) NotificationActions.all.forEach { commands.add(SessionCommand(it.id, Bundle.EMPTY)) }
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailablePlayerCommands(MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
            .setAvailableSessionCommands(commands.build())
            .setCustomLayout(if (allowed) buttons else emptyList())
            .build()
    }

    @OptIn(UnstableApi::class)
    fun handle(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        command: SessionCommand
    ): ListenableFuture<SessionResult> {
        if (!isAllowed(session, controller)) {
            return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
        }
        val action = NotificationActions.all.firstOrNull { it.id == command.customAction }
        val track = PulseServices.playerController(app).playbackState.value.currentTrack
        if (action == null || track == null) {
            return Futures.immediateFuture(SessionResult(SessionError.ERROR_UNKNOWN))
        }
        scope.launch { action.run(app, track) }
        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }

    fun release() = scope.cancel()
}
