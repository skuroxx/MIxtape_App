package com.example.integrations.discord

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Honest placeholder: no SDK in this build, so nothing can connect and nothing is ever reported as connected. */
object UnavailablePresenceBackend : PresenceBackend {
    override val isAvailable = false
    override val state: StateFlow<DiscordLinkState> = MutableStateFlow(DiscordLinkState.UNAVAILABLE)
    override val statusMessage: StateFlow<String?> =
        MutableStateFlow("The official Discord SDK is not included in this build.")
    override fun connect() = Unit
    override fun disconnect() = Unit
    override fun update(data: PresenceData?) = Unit
}
