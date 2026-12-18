package com.example.player

/**
 * Thread-safe, strictly bounded LRU + TTL registry mapping resolved stream URLs to their exact HTTP headers
 * so Media3's OkHttpDataSource injects the matching client User-Agent, Origin, Referer, and Visitor headers
 * across direct streams, 302 redirects, range requests, and DASH/HLS media segments.
 *
 * Explicitly protects both the active and standby deck stream identities regardless of header map equality
 * so registering hundreds of tracks with identical headers never grows unboundedly and never evicts live streams.
 */
object StreamHeaderRegistry {
    private const val MAX_ENTRIES = 96
    // Built once: getHeaders() runs for every request the player opens (every chunk included).
    private val ID_REGEX = Regex("""(?:[?&]id=|/id/)([^&/]+)""")
    private val EI_REGEX = Regex("""(?:[?&]ei=|/ei/)([^&/]+)""")
    internal const val ENTRY_TTL_MS = 6L * 60L * 60L * 1000L

    private data class Entry(
        val headers: Map<String, String>,
        val savedAtMs: Long
    )

    private val lock = Any()
    private val entriesByUrl = LinkedHashMap<String, Entry>(MAX_ENTRIES + 8, 0.75f, true)
    private val entriesByKey = LinkedHashMap<String, Entry>(MAX_ENTRIES + 8, 0.75f, true)

    @Volatile private var activeUrl: String? = null
    @Volatile private var activeKey: String? = null
    @Volatile private var activeStreamHeaders: Map<String, String> = emptyMap()

    @Volatile private var standbyUrl: String? = null
    @Volatile private var standbyKey: String? = null
    @Volatile private var standbyStreamHeaders: Map<String, String> = emptyMap()

    fun register(
        url: String,
        headers: Map<String, String>,
        setAsActive: Boolean = true,
        isStandby: Boolean = false
    ) {
        if (url.isBlank() || headers.isEmpty()) return
        val cleanHeaders = headers.filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
        if (cleanHeaders.isEmpty()) return
        val key = extractStreamKey(url)
        val now = System.currentTimeMillis()
        synchronized(lock) {
            if (setAsActive) {
                activeUrl = url
                activeKey = key
                activeStreamHeaders = cleanHeaders
                if (standbyUrl == url || (key != null && standbyKey == key)) {
                    standbyUrl = null
                    standbyKey = null
                    standbyStreamHeaders = emptyMap()
                }
            } else if (isStandby) {
                standbyUrl = url
                standbyKey = key
                standbyStreamHeaders = cleanHeaders
            }
            val entry = Entry(cleanHeaders, now)
            entriesByUrl[url] = entry
            if (key != null) {
                entriesByKey[key] = entry
            }
            pruneLocked(now)
        }
    }

    /** Protects standby deck headers without overriding the currently playing active deck headers. */
    fun setStandby(url: String?, headers: Map<String, String> = emptyMap()) {
        if (url.isNullOrBlank()) {
            synchronized(lock) {
                standbyUrl = null
                standbyKey = null
                standbyStreamHeaders = emptyMap()
            }
            return
        }
        val key = extractStreamKey(url)
        synchronized(lock) {
            standbyUrl = url
            standbyKey = key
            val resolved = if (headers.isNotEmpty()) {
                headers.filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
            } else {
                entriesByUrl[url]?.headers
                    ?: key?.let { entriesByKey[it]?.headers }
                    ?: emptyMap()
            }
            if (resolved.isNotEmpty()) {
                standbyStreamHeaders = resolved
                val now = System.currentTimeMillis()
                entriesByUrl[url] = Entry(resolved, now)
                if (key != null) entriesByKey[key] = Entry(resolved, now)
                pruneLocked(now)
            }
        }
    }

    /** Promotes a previously registered (e.g. prefetched or standby) stream's headers to active upon transition. */
    fun activate(url: String?, headers: Map<String, String> = emptyMap()) {
        if (headers.isNotEmpty() && !url.isNullOrBlank()) {
            register(url, headers, setAsActive = true)
            return
        }
        if (url.isNullOrBlank()) return
        val key = extractStreamKey(url)
        synchronized(lock) {
            val found = entriesByUrl[url]?.headers
                ?: key?.let { entriesByKey[it]?.headers }
                ?: if (url == standbyUrl || (key != null && key == standbyKey)) standbyStreamHeaders else null
            activeUrl = url
            activeKey = key
            if (!found.isNullOrEmpty()) {
                activeStreamHeaders = found
            }
            if (standbyUrl == url || (key != null && standbyKey == key)) {
                standbyUrl = null
                standbyKey = null
                standbyStreamHeaders = emptyMap()
            }
        }
    }

    private fun isProtectedUrlLocked(url: String): Boolean =
        url == activeUrl || url == standbyUrl

    private fun isProtectedKeyLocked(key: String): Boolean =
        key == activeKey || key == standbyKey

    private fun pruneLocked(nowMs: Long) {
        val urlIt = entriesByUrl.entries.iterator()
        while (urlIt.hasNext()) {
            val e = urlIt.next()
            if (nowMs - e.value.savedAtMs >= ENTRY_TTL_MS && !isProtectedUrlLocked(e.key)) {
                urlIt.remove()
            }
        }
        while (entriesByUrl.size > MAX_ENTRIES) {
            val victim = entriesByUrl.keys.firstOrNull { !isProtectedUrlLocked(it) }
                ?: entriesByUrl.keys.firstOrNull()
                ?: break
            entriesByUrl.remove(victim)
        }

        val keyIt = entriesByKey.entries.iterator()
        while (keyIt.hasNext()) {
            val e = keyIt.next()
            if (nowMs - e.value.savedAtMs >= ENTRY_TTL_MS && !isProtectedKeyLocked(e.key)) {
                keyIt.remove()
            }
        }
        while (entriesByKey.size > MAX_ENTRIES) {
            val victim = entriesByKey.keys.firstOrNull { !isProtectedKeyLocked(it) }
                ?: entriesByKey.keys.firstOrNull()
                ?: break
            entriesByKey.remove(victim)
        }
    }

    fun getHeaders(url: String): Map<String, String> {
        val now = System.currentTimeMillis()
        val key = extractStreamKey(url)
        synchronized(lock) {
            entriesByUrl[url]?.let { entry ->
                if (now - entry.savedAtMs < ENTRY_TTL_MS || isProtectedUrlLocked(url)) {
                    return entry.headers
                }
                entriesByUrl.remove(url)
            }
            if (key != null) {
                entriesByKey[key]?.let { entry ->
                    if (now - entry.savedAtMs < ENTRY_TTL_MS || isProtectedKeyLocked(key)) {
                        return entry.headers
                    }
                    entriesByKey.remove(key)
                }
            }
            if (url == standbyUrl || (key != null && key == standbyKey)) {
                if (standbyStreamHeaders.isNotEmpty()) return standbyStreamHeaders
            }
            if (url == activeUrl || (key != null && key == activeKey)) {
                if (activeStreamHeaders.isNotEmpty()) return activeStreamHeaders
            }
        }
        if (isYouTubeMediaHost(url)) {
            return activeStreamHeaders
        }
        return emptyMap()
    }

    fun size(): Int = synchronized(lock) { entriesByUrl.size }

    fun keySize(): Int = synchronized(lock) { entriesByKey.size }

    fun clear() {
        synchronized(lock) {
            entriesByUrl.clear()
            entriesByKey.clear()
            activeUrl = null
            activeKey = null
            activeStreamHeaders = emptyMap()
            standbyUrl = null
            standbyKey = null
            standbyStreamHeaders = emptyMap()
        }
    }

    private fun extractStreamKey(url: String): String? {
        val idMatch = ID_REGEX.find(url)?.groupValues?.getOrNull(1)
        if (!idMatch.isNullOrBlank()) return "id:$idMatch"
        val eiMatch = EI_REGEX.find(url)?.groupValues?.getOrNull(1)
        if (!eiMatch.isNullOrBlank()) return "ei:$eiMatch"
        return null
    }

    private fun isYouTubeMediaHost(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("googlevideo.com") ||
            lower.contains("youtube.com") ||
            lower.contains("ytimg.com")
    }
}
