package com.example.data.constants

/**
 * YouTube Music InnerTube Category-isolated search params tokens (base64 protobuf).
 *
 * Reference tokens (from community reverse engineering of YouTube Music WEB_REMIX / LastWave):
 * - Songs: EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D
 * - Albums: EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D
 * - Artists: EgWKAQIgAWoKEAkQAxAEEAMQBA%3D%3D
 * - Playlists: EgWKAQIoAWoKEAkQBxAFEAMQBA%3D%3D
 *
 * NOTE: Need to verify they are still valid periodically as tokens may change with YouTube updates.
 */
object YtParams {
    const val SONGS = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"
    const val ALBUMS = "EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D"
    const val ARTISTS = "EgWKAQIgAWoKEAkQAxAEEAMQBA%3D%3D"
    const val PLAYLISTS = "EgWKAQIoAWoKEAkQBxAFEAMQBA%3D%3D"
}

enum class SearchCategory(val label: String, val params: String) {
    /** Not a request of its own: the view model runs the four category searches together and merges them. */
    ALL("All", YtParams.SONGS),
    SONGS("Songs", YtParams.SONGS),
    ALBUMS("Albums", YtParams.ALBUMS),
    ARTISTS("Artists", YtParams.ARTISTS),
    PLAYLISTS("Playlists", YtParams.PLAYLISTS)
}
