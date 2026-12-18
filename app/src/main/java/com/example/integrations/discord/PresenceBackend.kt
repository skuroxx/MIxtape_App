package com.example.integrations.discord

import kotlinx.coroutines.flow.StateFlow

enum class DiscordLinkState { UNAVAILABLE, DISCONNECTED, CONNECTING, CONNECTED, ERROR }

/**
 * The only seam to Discord. A real implementation wraps the OFFICIAL Discord Social SDK and signs the user in through
 * Discord's own OAuth flow, so Mixtape never sees a token or password. Until that SDK is added to the build,
 * [UnavailablePresenceBackend] is used and the UI says so plainly.
 */
interface PresenceBackend {
    /** True only when the SDK is really present in this build. */
    val isAvailable: Boolean
    val state: StateFlow<DiscordLinkState>
    /** Human readable status/error, never containing credentials. */
    val statusMessage: StateFlow<String?>
    fun connect()
    fun disconnect()
    /** null clears the presence. */
    fun update(data: PresenceData?)
}
