package com.zionhuang.innertube.models.body

import com.zionhuang.innertube.models.Context
import kotlinx.serialization.Serializable

@Serializable
data class PlaylistCreateBody(val context: Context, val title: String, val privacyStatus: String = "PRIVATE")

@Serializable
data class PlaylistCreateResponse(val playlistId: String? = null)

@Serializable
data class PlaylistDeleteBody(val context: Context, val playlistId: String)

@Serializable
data class PlaylistEditBody(val context: Context, val playlistId: String, val actions: List<Action>) {
    @Serializable
    data class Action(
        val action: String,
        val addedVideoId: String? = null,
        val dedupeOption: String? = null,
        val setVideoId: String? = null,
        val removedVideoId: String? = null,
        val playlistName: String? = null,
    )
}
