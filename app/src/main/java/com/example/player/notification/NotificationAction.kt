package com.example.player.notification

import android.app.Application
import androidx.media3.session.CommandButton
import com.example.data.model.TrackItem

/** One extra notification button. To add one: implement this, then list it in [NotificationActions]. */
interface NotificationAction {
    /** Unique id of the session command. */
    val id: String
    fun button(track: TrackItem, likedIds: Set<String>): CommandButton.Builder
    suspend fun run(app: Application, track: TrackItem)
}

/** The only list to edit when adding or removing a button. */
object NotificationActions {
    val all: List<NotificationAction> = listOf(LikeAction)
}
