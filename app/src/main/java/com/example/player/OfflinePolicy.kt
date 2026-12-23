package com.example.player

/** Pure rules for offline-first mode, free of Android types so they are unit-testable. */
internal object OfflinePolicy {
    /**
     * May this song start while offline mode is on? On-device and downloaded songs always can; a streamed song only if
     * every byte of it is already in the audio cache (a partly cached song would stop mid-way).
     */
    fun canPlay(offlineMode: Boolean, isOnDeviceOrDownloaded: Boolean, fullyCached: Boolean): Boolean =
        !offlineMode || isOnDeviceOrDownloaded || fullyCached

    /** Looking ahead (resolving, preloading, warming) is network work, so it stops entirely in offline mode. */
    fun allowsNetworkLookahead(offlineMode: Boolean): Boolean = !offlineMode
}
