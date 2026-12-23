package com.example.data.atmos

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Where the Atmos addon lives. Built only from a valid https URL: the app does not allow cleartext traffic, and an
 * addon on plain http would also leak what the person listens to.
 */
data class AtmosConfig(val baseUrl: HttpUrl) {
    companion object {
        /** Null when the feature is off or the URL is blank / not https, so "no config" always means "do nothing". */
        fun from(enabled: Boolean, rawUrl: String): AtmosConfig? {
            if (!enabled) return null
            val url = rawUrl.trim().toHttpUrlOrNull() ?: return null
            if (!url.isHttps) return null
            return AtmosConfig(url)
        }
    }
}

/** What a genuine Atmos answer from the addon says about the stream. */
data class AtmosStreamInfo(
    val manifestUrl: String,
    val sampleRateHz: Int,
    val bitrateBps: Int,
    val container: String
)

/** Outcome of reading the addon's JSON. Only [Genuine] may ever be played as Atmos. */
sealed class AtmosParseResult {
    data class Genuine(val info: AtmosStreamInfo) : AtmosParseResult()

    /** Valid answer, but not a genuine Atmos stream (stereo / lossless fallback, DRM, wrong codec ...). */
    data class NotAtmos(val reason: String) : AtmosParseResult()

    /** The body could not be read at all. */
    data class Invalid(val reason: String) : AtmosParseResult()
}
