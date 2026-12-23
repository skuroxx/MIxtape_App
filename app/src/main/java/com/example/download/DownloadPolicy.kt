package com.example.download

/** Pure rules for when a new download may start. Free of Android types so they are unit-testable. */
internal object DownloadPolicy {
    enum class BlockReason { OFFLINE_MODE, WIFI_ONLY }

    /** @return why the download must not start now, or null when it may start. The caller words the message. */
    fun blockReason(offlineMode: Boolean, wifiOnly: Boolean, onMeteredNetwork: Boolean): BlockReason? = when {
        offlineMode -> BlockReason.OFFLINE_MODE
        wifiOnly && onMeteredNetwork -> BlockReason.WIFI_ONLY
        else -> null
    }
}
