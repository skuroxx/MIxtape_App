package com.example.net

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * Offline-first mode (Settings > Playback). While on, nothing may use the network: the shared HTTP stack refuses every
 * request before it reaches DNS or a socket, and the player only starts songs that are on the device, downloaded, or
 * fully cached. Everything built from [NetworkResilience] (stream resolving, the audio cache, artwork, lyrics, updates)
 * inherits the gate, so there is one place to enforce it.
 */
object OfflineMode {
    @Volatile
    var enabled: Boolean = false
        private set

    fun set(on: Boolean) {
        enabled = on
    }
}

/** Thrown instead of touching the network while [OfflineMode] is on. Never retried. */
class OfflineModeException : IOException("Offline mode is on")

/** First in the chain (before the retry interceptor), so a blocked request is never retried or resolved. */
class OfflineModeInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        if (OfflineMode.enabled) throw OfflineModeException()
        return chain.proceed(chain.request())
    }
}
