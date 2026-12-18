package com.example.player

/** Why a saved stream was or was not reused without resolving again. Shared by the UI hint and the real start. */
internal enum class ReuseReason {
    FULLY_CACHED,
    UNEXPIRED_URL,
    NO_ENTRY,
    UNSUPPORTED_TRANSPORT,
    BLOCKED_AFTER_FAILURE,
    NETWORK_CHANGED,
    EXPIRED_OR_SHORT,
    OFFLINE
}

internal data class ReuseDecision(val reuse: Boolean, val reason: ReuseReason)

/**
 * The first network callback after the app starts only tells us which network we are on: it is the baseline, not a
 * switch. Only a move from one known network to a different one is a real change (saved stream URLs are bound to the
 * IP that resolved them).
 */
internal fun isRealNetworkChange(previous: Any?, active: Any?): Boolean =
    previous != null && active != null && previous != active

/** The saved URL has to outlive the rest of the song from the start position, plus this margin. */
internal const val REUSE_VALIDITY_MARGIN_SEC = 180L

internal fun neededUrlValiditySec(durationMs: Long, startPosMs: Long): Long =
    if (durationMs > 0L) ((durationMs - startPosMs.coerceAtLeast(0L)).coerceAtLeast(0L) / 1000L) + REUSE_VALIDITY_MARGIN_SEC
    else REUSE_VALIDITY_MARGIN_SEC

/** Transports whose saved URL can be opened again as is. Synthetic DASH (pulse-dash://) cannot. */
internal fun isReusableTransport(transportLabel: String, playbackUri: String): Boolean =
    (transportLabel.equals("DIRECT", ignoreCase = true) || transportLabel.equals("PROGRESSIVE", ignoreCase = true)) &&
        playbackUri.startsWith("http", ignoreCase = true)

/**
 * Pure decision: may a saved stream start playing with zero resolve?
 * Fully cached audio always may (it needs no URL). Otherwise the URL must be of a reusable transport, not have failed
 * when reused before, outlive the song, have been resolved on the current network and the device must be online.
 */
internal fun decideStreamReuse(
    hasEntry: Boolean,
    transportLabel: String,
    playbackUri: String,
    fullyCached: Boolean,
    blockedAfterFailure: Boolean,
    urlValidLongEnough: Boolean,
    resolvedAtMs: Long,
    lastNetworkChangeAtMs: Long,
    online: Boolean
): ReuseDecision {
    if (!hasEntry) return ReuseDecision(false, ReuseReason.NO_ENTRY)
    if (fullyCached) return ReuseDecision(true, ReuseReason.FULLY_CACHED)
    if (!isReusableTransport(transportLabel, playbackUri)) return ReuseDecision(false, ReuseReason.UNSUPPORTED_TRANSPORT)
    if (blockedAfterFailure) return ReuseDecision(false, ReuseReason.BLOCKED_AFTER_FAILURE)
    if (resolvedAtMs < lastNetworkChangeAtMs) return ReuseDecision(false, ReuseReason.NETWORK_CHANGED)
    if (!urlValidLongEnough) return ReuseDecision(false, ReuseReason.EXPIRED_OR_SHORT)
    if (!online) return ReuseDecision(false, ReuseReason.OFFLINE)
    return ReuseDecision(true, ReuseReason.UNEXPIRED_URL)
}
