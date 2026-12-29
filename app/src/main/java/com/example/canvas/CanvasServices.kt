package com.example.canvas

import android.content.Context
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Credentials for external music sources, kept in app-private storage.
 * Defaults use public zero-auth embed tokens from OpenTune.
 */
class CanvasCredentialsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("canvas_credentials", Context.MODE_PRIVATE)

    var appleDeveloperToken: String? get() = prefs.getString("apple", null); set(v) = put("apple", v)
    var appleWebToken: String? get() = prefs.getString("apple_web", null); set(v) = put("apple_web", v)
    var tidalToken: String? get() = prefs.getString("tidal", null); set(v) = put("tidal", v)
    var storefront: String get() = prefs.getString("storefront", "us") ?: "us"; set(v) = put("storefront", v)
    var countryCode: String get() = prefs.getString("country", "US") ?: "US"; set(v) = put("country", v)

    private fun put(k: String, v: String?) = prefs.edit().apply { if (v.isNullOrBlank()) remove(k) else putString(k, v.trim()) }.apply()
}

/** One service provider for both Dynamic Video (Canvas) and Static HD Artwork resolvers. */
object CanvasServices {
    @Volatile private var canvasResolverInstance: CanvasArtworkResolver? = null
    @Volatile private var hdResolverInstance: HdArtworkResolver? = null
    @Volatile private var store: CanvasCredentialsStore? = null
    @Volatile private var canvasCacheInstance: CanvasCache? = null

    /** Mirrors the "Spotify Canvas Video" switch; while off, the Spotify provider does nothing. */
    @Volatile var spotifyEnabled: Boolean = true

    /** Mirrors the "Spotify lyrics" switch (needs a logged-in Spotify session as well). */
    @Volatile var spotifyLyricsEnabled: Boolean = true

    @Volatile private var spotifyProviderInstance: SpotifyCanvasProvider? = null
    @Volatile private var appleProviderInstance: AppleMusicCanvasProvider? = null
    private val artistEditorialMem = java.util.concurrent.ConcurrentHashMap<String, ArtistEditorialCacheEntry>()

    private data class ArtistEditorialCacheEntry(val editorial: ArtistEditorial?, val fetchedAtMs: Long)
    private const val ARTIST_EDITORIAL_CACHE_TTL_MS = 7L * 24 * 3600 * 1000
    private const val ARTIST_EDITORIAL_MISS_TTL_MS = 3L * 24 * 3600 * 1000

    /**
     * Fetches the artist's own Apple Music editorial video/artwork (NOT a top song's motion artwork).
     * Caches both positive hits and negative answers (no video), while ignoring transient errors so
     * an offline visit never blanks the header for days (matching SimpMusic's ArtistViewModel).
     */
    suspend fun artistEditorial(context: Context, artistName: String): ArtistEditorial? {
        val cleaned = artistName.trim()
        if (cleaned.isBlank() || !animatedEnabled) return null
        val key = cleaned.lowercase(java.util.Locale.ROOT)
        val now = System.currentTimeMillis()
        val mem = artistEditorialMem[key]
        if (mem != null) {
            val ttl = if (mem.editorial != null) ARTIST_EDITORIAL_CACHE_TTL_MS else ARTIST_EDITORIAL_MISS_TTL_MS
            if (now - mem.fetchedAtMs <= ttl) return mem.editorial
        }

        val prefs = context.applicationContext.getSharedPreferences("artist_editorial_cache_v3", Context.MODE_PRIVATE)
        val diskRaw = prefs.getString(key, null)
        if (diskRaw != null) {
            val parsed = runCatching {
                val j = org.json.JSONObject(diskRaw)
                val ts = j.optLong("ts", 0L)
                val hasHit = j.optBoolean("hit", false)
                val ttl = if (hasHit) ARTIST_EDITORIAL_CACHE_TTL_MS else ARTIST_EDITORIAL_MISS_TTL_MS
                if (now - ts <= ttl) {
                    val ed = if (hasHit) ArtistEditorial(
                        artistName = j.optString("name", cleaned),
                        squareVideoUrl = j.optString("sq").takeIf { it.isNotBlank() },
                        tallVideoUrl = j.optString("tall").takeIf { it.isNotBlank() },
                        wideVideoUrl = j.optString("wide").takeIf { it.isNotBlank() },
                        heroImageUrl = j.optString("img").takeIf { it.isNotBlank() },
                        logoUrl = j.optString("logo").takeIf { it.isNotBlank() },
                        logoAccentHex = j.optString("logoHex").takeIf { it.isNotBlank() }
                    ) else null
                    ArtistEditorialCacheEntry(ed, ts)
                } else null
            }.getOrNull()
            if (parsed != null) {
                artistEditorialMem[key] = parsed
                return parsed.editorial
            }
        }

        resolver(context)
        val apple = appleProviderInstance ?: return null
        val result = apple.fetchArtistEditorial(cleaned)
        if (result.isFailure) return mem?.editorial
        val editorial = result.getOrNull()
        val entry = ArtistEditorialCacheEntry(editorial, now)
        artistEditorialMem[key] = entry
        runCatching {
            val j = org.json.JSONObject()
                .put("ts", now)
                .put("hit", editorial != null)
            if (editorial != null) {
                j.put("name", editorial.artistName)
                j.put("sq", editorial.squareVideoUrl.orEmpty())
                j.put("tall", editorial.tallVideoUrl.orEmpty())
                j.put("wide", editorial.wideVideoUrl.orEmpty())
                j.put("img", editorial.heroImageUrl.orEmpty())
                j.put("logo", editorial.logoUrl.orEmpty())
                j.put("logoHex", editorial.logoAccentHex.orEmpty())
            }
            prefs.edit().putString(key, j.toString()).apply()
        }
        return editorial
    }

    /** Spotify lyrics for a song as LRC text, or null. Same login session and throttle as Canvas. */
    suspend fun spotifyLyricsLrc(context: Context, query: CanvasQuery): String? {
        resolver(context)
        return spotifyProviderInstance?.fetchLyricsLrc(query)
    }

    /** Why the last Spotify library read failed, or null. */
    fun spotifyLibraryError(): String? = spotifyProviderInstance?.lastLibraryError

    suspend fun spotifyPlaylists(context: Context): List<Pair<String, String>>? {
        resolver(context)
        return spotifyProviderInstance?.fetchMyPlaylists()
    }

    suspend fun spotifyPlaylistTracks(context: Context, id: String): SpotifyTrackList? {
        resolver(context)
        return spotifyProviderInstance?.fetchPlaylistTracks(id)
    }

    suspend fun spotifyLikedTracks(context: Context): SpotifyTrackList? {
        resolver(context)
        return spotifyProviderInstance?.fetchLikedTracks()
    }

    suspend fun spotifyArtist(context: Context, name: String): SpotifyArtistInfo? {
        resolver(context)
        return spotifyProviderInstance?.fetchArtist(name)
    }

    /** Mirrors the "Animated artwork" switch (Apple Music / Tidal loops). Needs no account. */
    @Volatile var animatedEnabled: Boolean = true

    @Volatile private var sessionInstance: SpotifySession? = null

    /** The saved Spotify `sp_dc` session. LOGGED_OUT = no-login mode (Apple Music). */
    fun session(context: Context): SpotifySession =
        sessionInstance ?: synchronized(this) {
            sessionInstance ?: SpotifySession(context.applicationContext).also { sessionInstance = it }
        }

    /** Spotify was connected / the switches changed: drop "none" answers, re-check non-Spotify videos online. */
    suspend fun onSourcesChanged(context: Context) {
        resolver(context)
        canvasCacheInstance?.onSourcesChanged(preferredSource = "spotify")
    }

    /** Signed out of Spotify: forget the cookie's results; Apple Music videos stay for offline use. */
    suspend fun onSpotifyLoggedOut(context: Context) {
        resolver(context)
        canvasCacheInstance?.onSourceRemoved("spotify")
    }

    /** Drops every remembered canvas answer (hits and misses) so a newly connected source is tried again. */
    suspend fun clearCanvasCache(context: Context) {
        resolver(context)
        canvasCacheInstance?.clear()
    }

    fun credentials(context: Context): CanvasCredentialsStore =
        store ?: synchronized(this) {
            store ?: CanvasCredentialsStore(context).also {
                store = it
                // a plaintext sp_dc from older builds must never stay here; the cookie now lives encrypted in SpotifySession
                context.applicationContext.getSharedPreferences("canvas_credentials", Context.MODE_PRIVATE)
                    .edit().remove("sp_dc").apply()
            }
        }

    /** Dynamic Motion Video resolver (Apple Music -> Tidal -> Deezer -> Spotify -> YouTube). */
    fun resolver(context: Context): CanvasArtworkResolver =
        canvasResolverInstance ?: synchronized(this) {
            canvasResolverInstance ?: buildCanvasResolver(context.applicationContext).also { canvasResolverInstance = it }
        }

    /** Static HD Cover Art resolver: Apple Music (3000x3000) -> Deezer (1000x1000) -> Tidal (1280x1280) -> YouTube (1200x1200). */
    fun hdResolver(context: Context): HdArtworkResolver =
        hdResolverInstance ?: synchronized(this) {
            hdResolverInstance ?: buildHdResolver(context.applicationContext).also { hdResolverInstance = it }
        }

    private fun buildHttpClient(): OkHttpClient =
        com.example.net.NetworkResilience.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()

    private fun buildCanvasResolver(app: Context): CanvasArtworkResolver {
        val creds = credentials(app)
        val http = buildHttpClient()
        val cache = CanvasCache(app).also { canvasCacheInstance = it }
        val session = session(app)
        return CanvasArtworkResolver(
            providers = listOf(
                // Priority: Spotify Canvas (only with a saved sp_dc session) -> Apple Music -> Tidal.
                // No-login mode: the Spotify provider returns nothing, so Apple Music wins.
                SpotifyCanvasProvider(
                    http, { spotifyEnabled }, session,
                    tokenSource = SpotifySessionTokenSource(store = PrefsTotpSecretStore(app)),
                    lyricsEnabled = { spotifyLyricsEnabled }
                )
                    .also { spotifyProviderInstance = it },
                Gated(
                    AppleMusicCanvasProvider(
                        http, { creds.appleDeveloperToken }, { creds.storefront },
                        loadToken = { creds.appleWebToken }, saveToken = { creds.appleWebToken = it }
                    ).also { appleProviderInstance = it }
                ) { animatedEnabled },
                Gated(AppleMusicM8tecCanvasProvider(http)) { animatedEnabled },
                Gated(TidalCanvasProvider(http, { creds.tidalToken }, { creds.countryCode })) { animatedEnabled }
            ),
            cache = cache,
            modeSuffix = { if (spotifyEnabled && session.cookie() != null) "|spotify_v2" else "" }
        )
    }

    /** Runs [inner] only while [on] is true; otherwise answers "no video" without touching the network. */
    private class Gated(private val inner: CanvasProvider, private val on: () -> Boolean) : CanvasProvider {
        override val name get() = inner.name
        override val timeoutMs get() = inner.timeoutMs
        override suspend fun fetch(query: CanvasQuery): Result<CanvasCandidate?> =
            if (on()) inner.fetch(query) else Result.success(null)
    }

    private fun buildHdResolver(app: Context): HdArtworkResolver {
        val creds = credentials(app)
        val http = buildHttpClient()
        val targetPx = com.example.ui.theme.DevicePerformanceTier.capabilities(app).recommendedHeroArtworkPx
        return HdArtworkResolver(
            providers = listOf(
                // Priority: Apple Music (matched size) -> Deezer -> Tidal -> YouTube
                AppleMusicHdArtworkProvider(http, targetSizePx = targetPx),
                DeezerHdArtworkProvider(http, targetSizePx = targetPx),
                TidalHdArtworkProvider(http, { creds.tidalToken }, targetSizePx = targetPx),
                YouTubeHdArtworkProvider()
            ),
            cache = HdArtworkCache(app)
        )
    }
}
