package com.example.player

/**
 * Buffer limits for one ExoPlayer deck. Pure data so it is unit-testable without Android.
 *
 * [prioritizeTime] is true everywhere: below [minBufferMs] the byte cap is ignored, so a hi-res / lossless stream
 * still gets its minimum playback cushion (reliable rebuffering). Above it, [targetBytes] stops the buffer growing
 * toward [maxBufferMs] at tens of MB per deck.
 */
internal data class BufferProfile(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val targetBytes: Int,
    val backBufferMs: Int,
    /** A standby deck (crossfade pre-load) stops loading once it holds this much: it only has to reach READY. */
    val standbyCapMs: Int
)

internal val NORMAL_BUFFER_PROFILE = BufferProfile(30_000, 120_000, 40 * 1024 * 1024, 15_000, 20_000)
internal val LOW_RAM_BUFFER_PROFILE = BufferProfile(12_000, 25_000, 16 * 1024 * 1024, 0, 12_000)

internal fun bufferProfileFor(lowRam: Boolean): BufferProfile =
    if (lowRam) LOW_RAM_BUFFER_PROFILE else NORMAL_BUFFER_PROFILE

/** True when a standby deck must pause loading. Never true for the active deck. */
internal fun standbyShouldHoldLoading(standby: Boolean, bufferedDurationUs: Long, profile: BufferProfile): Boolean =
    standby && bufferedDurationUs >= profile.standbyCapMs * 1_000L
