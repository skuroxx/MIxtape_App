package com.example.data.model

import com.example.audio.TrackMetadataFormatter
import android.util.LruCache
import androidx.compose.runtime.mutableIntStateOf

/**
 * One cover per song, everywhere.
 *
 * The same video id reaches the app through different lists (search, radio, home shelves) and each list can carry a
 * different thumbnail for it: the square album cover, or a 16:9 video frame. The mini player, the queue, the player
 * and the notification used to show whichever copy they happened to hold, so a song looked different from screen to
 * screen. Every track that enters the player is now run through [canonical]: the best-looking cover ever seen for
 * that video id (square album art beats a video frame) is remembered and used by all of them.
 */
object ArtworkRegistry {
    private const val MAX_ENTRIES = 400
    private val best = LruCache<String, String>(MAX_ENTRIES)
    private val videoIdRegex = Regex("[A-Za-z0-9_-]{11}")

    /** Bumped whenever a better cover is remembered, so screens that show [canonicalUrl] (mini player) refresh. */
    val version = mutableIntStateOf(0)

    /** True for a real YouTube video id (device songs and other sources use different ids). */
    fun isVideoId(id: String): Boolean = videoIdRegex.matches(id)

    /** Higher is better: verified catalogue master > square album art > unknown host > 16:9 video frame > nothing. */
    private fun score(url: String): Int = when {
        url.isBlank() -> 0
        isCatalogueCover(url) && (
            url.contains("mzstatic.com") ||
                url.contains("dzcdn.net") ||
                url.contains("tidal.com")
            ) -> 4
        url.contains("googleusercontent.com") || url.contains("ggpht.com") -> 3
        url.contains("ytimg.com/vi") || url.contains("ytimg.com/vi_webp") -> 1
        else -> 2
    }

    private val sizeWhRegex = Regex("=w(\\d+)-h\\d+")
    private val sizeSRegex = Regex("=s(\\d+)")
    private val sizeBbRegex = Regex("(\\d+)x\\d+bb")

    /** Extracts approximate pixel width from known CDN URLs so higher-res covers replace smaller cached copies. */
    internal fun urlPixelSize(url: String): Int {
        sizeWhRegex.find(url)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        sizeSRegex.find(url)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        sizeBbRegex.find(url)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        return when {
            url.contains("maxresdefault") -> 1280
            url.contains("sddefault") -> 640
            url.contains("hqdefault") -> 480
            url.contains("mqdefault") -> 320
            url.contains("/default.") -> 120
            else -> 0
        }
    }

    fun remember(videoId: String, url: String) {
        if (videoId.isBlank() || url.isBlank()) return
        val current = best.get(videoId)
        val newScore = score(url)
        val curScore = if (current != null) score(current) else -1
        // A catalogue lookup (Apple / Deezer / Tidal) is matched by text and can land on another release of the same
        // song (single vs album vs compilation). It may replace a video frame or nothing, but never the square album
        // cover the track's own source already supplied, otherwise the player shows a different picture than the lists.
        if (current != null && curScore >= 3 && isCatalogueCover(url) && !isCatalogueCover(current)) return
        if (current == null || newScore > curScore || (newScore == curScore && urlPixelSize(url) > urlPixelSize(current))) {
            best.put(videoId, url)
            if (current != null) version.intValue = version.intValue + 1
        }
    }

    /** The cover every screen should use for [track]. */
    fun canonicalUrl(track: TrackItem): String {
        remember(track.videoId, track.thumbnailUrl)
        val known = best.get(track.videoId) ?: track.thumbnailUrl
        if (known.isNotBlank()) return known
        // A song that reached a list without any picture still gets its own YouTube frame instead of a blank tile
        return if (videoIdRegex.matches(track.videoId)) "https://i.ytimg.com/vi/${track.videoId}/hqdefault.jpg" else known
    }

    /**
     * Same cover as [canonicalUrl] but read-only (never writes), so it is safe to call while composing. Used by the
     * mini player together with [version].
     */
    fun peekUrl(track: TrackItem): String {
        val known = best.get(track.videoId)
        return when {
            track.thumbnailUrl.isBlank() -> canonicalUrl(track)
            known != null && (
                score(known) > score(track.thumbnailUrl) ||
                    (score(known) == score(track.thumbnailUrl) && urlPixelSize(known) > urlPixelSize(track.thumbnailUrl))
                ) -> known
            else -> track.thumbnailUrl
        }
    }

    /** [track] with its canonical cover applied (same object if nothing changes). */
    fun canonical(track: TrackItem): TrackItem {
        val url = canonicalUrl(track)
        return if (url == track.thumbnailUrl) track else track.copy(thumbnailUrl = url)
    }

    /** Large version for the player, lock screen and notification (deterministic: no extra network lookup). */
    fun hdUrl(track: TrackItem, sizePx: Int = 1200): String = hdFromUrl(canonicalUrl(track), sizePx)

    private val googleSizeParam = Regex("=[ws]\\d+")
    private val googleSParam = Regex("=s(\\d+)")
    private val ytThumb = Regex("""(https?://i\d?\.ytimg\.com/vi(?:_webp)?/[^/]+/)[a-z0-9]+\.(jpg|webp)""")

    /**
     * The sharpest version of [url] the host can serve:
     *  - Google-hosted covers: any size parameter is raised, and a URL with none (served at a tiny default) gets one;
     *  - YouTube video frames (default.jpg is 120x90, hqdefault 480x360 with black bars): maxresdefault is 1280x720.
     */
    fun hdFromUrl(url: String, sizePx: Int): String {
        if (url.isBlank()) return url
        val google = url.contains("googleusercontent.com") || url.contains("ggpht.com")
        if (google) {
            val up = TrackMetadataFormatter.upscaleArtworkUrl(url, sizePx)
            val sUp = googleSParam.replace(up) { mr ->
                val cur = mr.groupValues.getOrNull(1)?.toIntOrNull() ?: 0
                if (cur < sizePx) "=w$sizePx-h$sizePx" else mr.value
            }
            return if (!googleSizeParam.containsMatchIn(sUp) && !sUp.contains('?')) "$sUp=w$sizePx-h$sizePx-l90-rj" else sUp
        }
        val m = ytThumb.find(url)
        if (m != null) return m.groupValues[1] + "maxresdefault." + m.groupValues[2]
        return url
    }

    private val appleSize = Regex("""\d+x\d+bb(?:-\d+)?\.\w+""")

    /**
     * Apple / iTunes covers are served up to their studio original (3000x3000). When the user picks
     * Original (2048px+) resolution, preserve full 3000x3000 studio master sharpness; otherwise match [px].
     */
    fun capAppleSize(url: String, px: Int = 2000): String {
        val target = if (px >= 2048) 3000 else px
        return if (url.contains("mzstatic.com")) appleSize.replace(url, "${target}x${target}bb.jpg") else url
    }

    /** True for covers that come from a catalogue (Apple / Deezer / Tidal), false for YouTube-hosted pictures. */
    fun isCatalogueCover(url: String): Boolean =
        url.isNotBlank() && !url.contains("googleusercontent.com") && !url.contains("ggpht.com") && !url.contains("ytimg.com")

    /**
     * Files to try for the full-screen cover, best first. The sharpest rendition of each URL comes first (a YouTube frame
     * is raised to maxresdefault instead of staying at the 120-480 px file it was listed with), then smaller files of the
     * same picture, and the URLs exactly as given come last so a rejected size parameter never leaves the player blank.
     */
    fun heroChain(url: String, fallbackUrl: String, sizePx: Int): List<String> =
        (fallbackChain(hdFromUrl(url, sizePx)) + fallbackChain(hdFromUrl(fallbackUrl, sizePx)) + listOf(url, fallbackUrl))
            .filter { it.isNotBlank() }.distinct().ifEmpty { listOf("") }

    /** [hd] first, then progressively smaller files of the same picture, so a missing file never means no cover. */
    fun fallbackChain(hd: String): List<String> {
        if (hd.isBlank()) return listOf(hd)
        val m = ytThumb.find(hd)
        if (m != null) {
            val base = m.groupValues[1]
            val ext = m.groupValues[2]
            return listOf(hd, base + "sddefault." + ext, base + "hqdefault." + ext).distinct()
        }
        val google = hd.contains("googleusercontent.com") || hd.contains("ggpht.com")
        if (google && Regex("=w(\\d+)-h\\d+").containsMatchIn(hd)) {
            return listOf(hd, hd.replace(Regex("=w\\d+-h\\d+"), "=w1200-h1200"), hd.replace(Regex("=w\\d+-h\\d+"), "=w544-h544")).distinct()
        }
        return listOf(hd)
    }
}
