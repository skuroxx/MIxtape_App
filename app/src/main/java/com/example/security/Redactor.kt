package com.example.security

import java.util.Locale

/**
 * Single place for log/diagnostic redaction (pure Kotlin, no Android dependencies, unit-testable).
 *
 * Rules:
 *  - URLs keep scheme + host + path; query values are redacted unless the parameter name is on [SAFE_QUERY_KEYS].
 *    Signed YouTube stream URLs (sig, lsig, n, pot, expire, ip, ...) therefore never reach the log.
 *  - Fragments and user-info are dropped.
 *  - Authorization / Cookie style values and bearer tokens inside free text are replaced.
 */
object Redactor {
    private const val MASK = "<redacted>"

    /** Query parameters that carry no secrets and are useful when diagnosing stream/format problems. */
    private val SAFE_QUERY_KEYS = setOf("itag", "mime", "clen", "dur", "c", "source", "ratebypass", "txp", "lang")

    private val URL_REGEX = Regex("""https?://[^\s"'<>)\]]+""", RegexOption.IGNORE_CASE)
    private val AUTH_HEADER_REGEX = Regex(
        """(?i)\b(authorization|proxy-authorization)\s*[:=]\s*(?:(?:bearer|basic)\s+)?[^\s\r\n]+"""
    )
    private val HEADER_REGEX = Regex(
        """(?i)\b(cookie|set-cookie|x-goog-visitor-id|x-goog-authuser)\s*[:=]\s*[^\r\n]+?(?=\s+https?://|\r|\n|$)"""
    )
    private val BEARER_REGEX = Regex("""(?i)\b(bearer|basic)\s+[A-Za-z0-9._~+/=-]{8,}""")
    private val KEY_VALUE_REGEX = Regex(
        """(?i)\b(token|access_token|refresh_token|sig|lsig|pot|po_token|visitor_?data|sapisid|sid|sp_dc|key|password)=([^&\s"']+)"""
    )

    /** Redacts a single URL string. Returns [MASK] for blank/unparseable input rather than echoing it. */
    fun url(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val noFragment = raw.substringBefore('#')
        val schemeEnd = noFragment.indexOf("://")
        if (schemeEnd <= 0) return MASK
        val scheme = noFragment.substring(0, schemeEnd).lowercase(Locale.ROOT)
        var rest = noFragment.substring(schemeEnd + 3)
        val path = rest.substringBefore('?')
        val query = if (rest.contains('?')) rest.substringAfter('?') else ""
        // strip user-info from the authority only (a '@' later in the path, e.g. /@channel, must survive)
        val authority = path.substringBefore('/')
        val hostAndPath = authority.substringAfter('@') + path.substring(authority.length)
        val safeQuery = query.split('&').filter { it.isNotEmpty() }.joinToString("&") { pair ->
            val name = pair.substringBefore('=')
            if (pair.contains('=') && name.lowercase(Locale.ROOT) in SAFE_QUERY_KEYS) pair else "$name=$MASK"
        }
        rest = if (safeQuery.isEmpty()) hostAndPath else "$hostAndPath?$safeQuery"
        return "$scheme://$rest"
    }

    /** Redacts URLs, auth headers, bearer tokens and token-like key=value pairs inside arbitrary text. */
    fun text(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        var s = AUTH_HEADER_REGEX.replace(raw) { "${it.groupValues[1]}: $MASK" }
        s = HEADER_REGEX.replace(s) { "${it.groupValues[1]}: $MASK" }
        s = BEARER_REGEX.replace(s) { "${it.groupValues[1]} $MASK" }
        s = URL_REGEX.replace(s) { url(it.value) }
        s = KEY_VALUE_REGEX.replace(s) { "${it.groupValues[1]}=$MASK" }
        return s
    }

    /** Exception summary that is safe to log: class name + redacted message, no stack of user data. */
    fun throwable(t: Throwable?): String =
        if (t == null) "" else "${t.javaClass.simpleName}: ${text(t.message)}"
}
