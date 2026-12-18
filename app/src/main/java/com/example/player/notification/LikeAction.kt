package com.example.player.notification

import android.app.Application
import androidx.media3.session.CommandButton
import com.example.data.model.TrackItem
import com.example.likes.LikeTrack

object LikeAction : NotificationAction {
    override val id = "com.example.action.TOGGLE_LIKE"

    override fun button(track: TrackItem, likedIds: Set<String>): CommandButton.Builder {
        val liked = track.videoId in likedIds
        return CommandButton.Builder(if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
            .setDisplayName(if (liked) "Unlike" else "Like")
    }

    override suspend fun run(app: Application, track: TrackItem) {
        LikeTrack.toggle(app, track)
    }
}
