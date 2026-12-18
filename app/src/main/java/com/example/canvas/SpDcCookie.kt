package com.example.canvas

/**
 * Pure parsing of what a person pastes for the Spotify `sp_dc` cookie. No Android dependencies (unit-testable).
 *
 * Accepted input: the bare value (`AQ...`), `sp_dc=AQ...`, or a whole `Cookie:` header / cookie-jar line that
 * contains an `sp_dc=` pair. Quotes, spaces and trailing semicolons are stripped.
 */
object SpDcCookie {
    private val pair = Regex("""(?:^|[;\s])sp_dc\s*=\s*([^;\s]+)""", RegexOption.IGNORE_CASE)
    private val shape = Regex("""^[A-Za-z0-9_\-.%~+/=]{40,1024}$""")

    /** The clean cookie value, or null if the text does not look like an `sp_dc` value. */
    fun normalize(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var v = raw.trim()
        pair.find(v)?.let { v = it.groupValues[1] }
        v = v.trim().trim('"', '\'', ';')
        return v.takeIf { shape.matches(it) }
    }

    /**
     * The `sp_dc` value from a cookie HEADER, or null when the header has no `sp_dc=` pair at all.
     * Unlike [normalize] this never mistakes some other long cookie (e.g. `__Host-device_id=...`) for the session,
     * which is what the in-app sign-in page needs: it looks at cookies on every page load, before anyone has logged in.
     */
    fun fromCookieHeader(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val value = pair.find(header)?.groupValues?.get(1) ?: return null
        return normalize(value)
    }

    /** Real values start with "AQ"; anything else is accepted but the UI can hint that it may be the wrong cookie. */
    fun looksTypical(value: String) = value.startsWith("AQ")
}
