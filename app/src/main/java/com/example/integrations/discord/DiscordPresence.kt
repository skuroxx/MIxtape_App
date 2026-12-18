package com.example.integrations.discord

import android.content.Context
import androidx.media3.common.Player
import com.example.BuildConfig
import kotlinx.coroutines.flow.StateFlow

/**
 * Follows the player and forwards song changes to the active [PresenceBackend].
 * Uses login-free local RPC via [SocialSdkPresenceBackend] when the official Discord app (`com.discord`)
 * is installed and `discord_partner_sdk.aar` is bundled; otherwise presence is unavailable.
 * Mixtape never handles a Discord user token.
 */
object DiscordPresence {
    /** The SDK bridge replaces this at startup once it exists; the default is the honest "unavailable" backend. */
    @Volatile var backend: PresenceBackend = UnavailablePresenceBackend

    val isAvailable: Boolean get() = backend.isAvailable && BuildConfig.DISCORD_APPLICATION_ID != "0"
    val isLoginFree: Boolean get() = backend is SocialSdkPresenceBackend && backend.isAvailable
    val state: StateFlow<DiscordLinkState> get() = backend.state
    val statusMessage: StateFlow<String?> get() = backend.statusMessage

    @Volatile private var enabled = false
    private var player: Player? = null
    private var last: PresenceData? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_MEDIA_METADATA_CHANGED, Player.EVENT_POSITION_DISCONTINUITY
                )
            ) push()
        }
    }

    /**
     * Picks [SocialSdkPresenceBackend] when `com.discord` is installed + Social SDK AAR is present (no sign-in),
     * else [UnavailablePresenceBackend].
     */
    fun selectBestBackend(context: Context): PresenceBackend {
        val app = context.applicationContext
        val social = SocialSdkPresenceBackend(app)
        val chosen: PresenceBackend = if (social.isAvailable) social else UnavailablePresenceBackend
        backend = chosen
        if (enabled && chosen.isAvailable) {
            chosen.connect()
            push()
        }
        return chosen
    }

    fun setEnabled(on: Boolean) {
        if (enabled == on) return
        enabled = on
        if (on) {
            if (isAvailable) backend.connect()
            push()
        } else {
            backend.update(null)
            if (isLoginFree) backend.disconnect()
            last = null
        }
    }

    fun disconnect() = backend.disconnect()

    fun attach(p: Player) { detach(); player = p; p.addListener(listener); push() }

    fun detach() {
        player?.removeListener(listener)
        player = null
        if (enabled && isAvailable) backend.update(null)
        last = null
    }

    private fun push() {
        if (!enabled || !isAvailable) return
        val p = player ?: return
        val md = p.mediaMetadata
        val data = PresenceMapper.map(
            title = md.title?.toString(),
            artist = (md.artist ?: md.albumArtist)?.toString(),
            isPlaying = p.isPlaying,
            positionMs = p.currentPosition,
            durationMs = p.duration, // C.TIME_UNSET is negative -> treated as unknown
            artworkUrl = md.artworkUri?.toString(),
            nowMs = System.currentTimeMillis(),
            album = md.albumTitle?.toString()
        )
        // skip no-op updates (same song, same play state, timer within 2 s) to stay inside Discord rate limits
        val prev = last
        if (prev != null && data != null && prev.details == data.details && prev.state == data.state &&
            kotlin.math.abs((prev.startMs ?: 0L) - (data.startMs ?: 0L)) < 2_000L && (prev.endMs == null) == (data.endMs == null)
        ) return
        if (prev == null && data == null) return
        last = data
        backend.update(data)
    }
}
