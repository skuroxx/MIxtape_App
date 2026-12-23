package com.example.data.music

import android.content.Context
import com.example.data.model.BrowseItemType
import com.example.player.PulseServices
import java.util.concurrent.ConcurrentHashMap

/** The artist's own picture from the YouTube Music artist card, not a song cover. */
object ArtistImages {
    private val cache = ConcurrentHashMap<String, String>()

    /** Null when offline or when no artist has exactly this name; the caller keeps its cover art then. */
    suspend fun find(context: Context, name: String): String? {
        val key = name.trim().lowercase()
        if (key.isEmpty()) return null
        cache[key]?.let { return it.ifEmpty { null } }
        val app = context.applicationContext as? android.app.Application ?: return null
        val results = PulseServices.repository(app).searchArtists(name).getOrNull()
            ?: return null // a failed request is not cached, so it is tried again later
        // exact name only: a wrong person's face is worse than a song cover
        val url = results.firstOrNull { it.type == BrowseItemType.ARTIST && it.title.trim().lowercase() == key }
            ?.thumbnail.orEmpty()
        cache[key] = url
        return url.ifEmpty { null }
    }
}
