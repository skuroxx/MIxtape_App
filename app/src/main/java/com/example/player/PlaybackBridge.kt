package com.example.player

/**
 * Connects the media session (notification, lock screen, Bluetooth / headset buttons) and in-process
 * dual-deck crossfade host to [PulsePlayerController].
 */
object PlaybackBridge {
    @Volatile var onSkipNext: (() -> Unit)? = null
    @Volatile var onSkipPrevious: (() -> Unit)? = null
    @Volatile var deckHost: CrossfadeDeckHost? = null
    @Volatile var onDeckHostAttached: ((CrossfadeDeckHost) -> Unit)? = null
}
