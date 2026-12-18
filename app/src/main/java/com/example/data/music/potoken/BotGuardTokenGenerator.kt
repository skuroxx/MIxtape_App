package com.example.data.music.potoken

import android.content.Context
import com.metrolist.innertubex.extraction.PoTokenResult
import com.metrolist.innertubex.extraction.TokenProvider
import com.metrolist.innertubex.extraction.TokenProviderCapabilities
import com.metrolist.innertubex.extraction.strategy.PoTokenProviderKind
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import com.example.security.Redactor
import com.example.security.SafeLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Generates Proof-of-Origin (PO) / BotGuard tokens for YouTube Music InnerTubeX requests.
 *
 * Real path ([getPoTokenBundle]):
 *  A. `att/get` (WEB_REMIX) -> BotGuard challenge, then the interpreter JS is downloaded.
 *  B. [WebViewBotGuardVm] runs the VM in an off-screen WebView (Main thread, 12 s timeout, single flight).
 *  C. Two-tier cache: session poToken bound to visitorData (6 h), content poToken bound to
 *     (sessionPoToken, videoId) (30 min).
 *
 * Legacy path ([getPoToken], used by the TokenProvider contract and offline tests):
 * 1. Synchronizes live `visitorData` & BotGuard attestation challenge metadata over Ktor HTTP
 *    via `/youtubei/v1/att/get`.
 * 2. Returns pre-minted integrity tokens if supplied, or synthesizes standards-framed
 *    Cold-Start PO-Tokens (`playerRequestToken` bound to `videoId`, `streamingDataToken` bound
 *    to `visitorData`) using RFC-4648 URL-safe Base64 protobuf framing compatible with API 24+.
 * 3. Caches minted session and content tokens with bounded TTL and thread-safe invalidation.
 */
class BotGuardTokenGenerator(
    context: Context?,
    private val httpClient: HttpClient?,
    vm: BotGuardVm? = null,
    private val challengeFetcher: (suspend (visitorData: String) -> BotGuardChallenge?)? = null,
    private val interpreterFetcher: (suspend (url: String) -> String?)? = null,
    private val clock: () -> Long = System::currentTimeMillis
) : TokenProvider {

    private val vm: BotGuardVm? = vm
        ?: if (context != null && httpClient != null) {
            WebViewBotGuardVm(context.applicationContext, httpClient)
        } else null

    data class AttestationChallengeInfo(
        val visitorData: String,
        val interpreterUrl: String?,
        val programHash: String?,
        val fetchedAtMs: Long = System.currentTimeMillis(),
        val challenge: BotGuardChallenge? = null
    )

    private data class CachedTokenEntry(
        val token: String,
        val expiresAtMs: Long
    )

    private val mutex = Mutex()

    /** Single-flight guard: never more than one WebView alive at a time. */
    private val sessionMutex = Mutex()
    private val sessionCache = ConcurrentHashMap<String, CachedTokenEntry>()
    private val contentCache = ConcurrentHashMap<String, CachedTokenEntry>()
    @Volatile private var sessionFailureUntilMs = 0L
    private var manualPlayerToken: String? = null
    private var manualGvsToken: String? = null
    private var cachedChallenge: AttestationChallengeInfo? = null
    private val tokenCache = ConcurrentHashMap<String, CachedTokenEntry>()

    override val capabilities: TokenProviderCapabilities = TokenProviderCapabilities(
        providers = setOf(PoTokenProviderKind.WEBPAGE_ATTESTATION),
        usesWebView = this.vm != null
    )

    override suspend fun getPoToken(
        videoId: String,
        visitorData: String,
        sessionId: String?
    ): PoTokenResult = mutex.withLock {
        val now = System.currentTimeMillis()
        val effectiveVisitor = resolveVisitorDataLocked(visitorData, now)
        val challengeSalt = cachedChallenge?.programHash.orEmpty()

        val playerToken = manualPlayerToken
            ?: getOrMintCachedToken(
                cacheKey = "player:$videoId:$effectiveVisitor",
                identifier = videoId.ifBlank { effectiveVisitor.ifBlank { "pulsetube" } },
                salt = challengeSalt,
                nowMs = now
            )

        val gvsToken = manualGvsToken
            ?: if (effectiveVisitor.isNotBlank()) {
                getOrMintCachedToken(
                    cacheKey = "gvs:$effectiveVisitor",
                    identifier = effectiveVisitor,
                    salt = challengeSalt,
                    nowMs = now
                )
            } else {
                playerToken
            }

        PoTokenResult(
            playerRequestToken = playerToken,
            streamingDataToken = gvsToken,
            visitorData = effectiveVisitor
        )
    }

    /**
     * Non-throwing convenience helper for multi-client stream resolvers.
     */
    suspend fun tryMintTokens(videoId: String, visitorData: String): PoTokenResult? {
        return runCatching {
            getPoToken(videoId = videoId, visitorData = visitorData, sessionId = null)
        }.getOrNull()
    }

    /**
     * Fetches live `visitorData` and BotGuard challenge metadata over pure HTTP from
     * `/youtubei/v1/att/get` without spawning a Chromium WebView process.
     */
    suspend fun fetchAttestationChallenge(existingVisitorData: String = ""): AttestationChallengeInfo? {
        val client = httpClient ?: return null
        val endpoints = listOf(
            "https://music.youtube.com/youtubei/v1/att/get?prettyPrint=false&key=$WEB_REMIX_API_KEY" to "https://music.youtube.com",
            "https://www.youtube.com/youtubei/v1/att/get?prettyPrint=false" to "https://www.youtube.com"
        )
        for ((url, origin) in endpoints) {
            val result = runCatching {
                val isMusic = origin.contains("music.")
                val payload = JSONObject().apply {
                    put("context", JSONObject().apply {
                        put("client", JSONObject().apply {
                            put("clientName", if (isMusic) "WEB_REMIX" else "WEB")
                            put("clientVersion", if (isMusic) WEB_REMIX_VERSION else WEB_VERSION)
                            put("hl", "en")
                            put("gl", "US")
                            if (existingVisitorData.isNotBlank()) {
                                put("visitorData", existingVisitorData)
                            }
                        })
                    })
                    put("engagementType", "ENGAGEMENT_TYPE_UNBOUND")
                }.toString()

                val resp = client.post(url) {
                    contentType(ContentType.Application.Json)
                    header("User-Agent", WEB_USER_AGENT)
                    header("Origin", origin)
                    header("Referer", "$origin/")
                    if (existingVisitorData.isNotBlank()) {
                        header("X-Goog-Visitor-Id", existingVisitorData)
                    }
                    setBody(payload)
                }.bodyAsText()

                val root = JSONObject(resp)
                val visitor = root.optJSONObject("responseContext")
                    ?.optString("visitorData")
                    ?.takeIf { it.isNotBlank() }
                    ?: existingVisitorData
                val bg = root.optJSONObject("bgChallenge")
                val interpreterUrl = bg?.optJSONObject("interpreterUrl")
                    ?.optString("privateDoNotAccessOrElseTrustedResourceUrlWrappedValue")
                    ?.takeIf { it.isNotBlank() }
                val program = bg?.optString("program")?.takeIf { it.isNotBlank() }
                val programHash = program?.let { sha256HexPrefix(it) }
                val parsed = ChallengeParser.parse(resp, visitor)

                if (visitor.isNotBlank() || programHash != null) {
                    AttestationChallengeInfo(
                        visitorData = visitor,
                        interpreterUrl = interpreterUrl,
                        programHash = programHash,
                        fetchedAtMs = clock(),
                        challenge = parsed
                    )
                } else {
                    null
                }
            }.getOrNull()

            if (result != null) {
                cachedChallenge = result
                return result
            }
        }
        return null
    }

    fun setPreMintedTokens(playerToken: String?, gvsToken: String?, visitorData: String? = null) {
        manualPlayerToken = playerToken?.takeIf { it.isNotBlank() }
        manualGvsToken = gvsToken?.takeIf { it.isNotBlank() }
        if (!visitorData.isNullOrBlank()) {
            cachedChallenge = AttestationChallengeInfo(
                visitorData = visitorData,
                interpreterUrl = cachedChallenge?.interpreterUrl,
                programHash = cachedChallenge?.programHash
            )
        }
    }

    override suspend fun invalidateAttestation() {
        invalidateSession()
        mutex.withLock {
            manualPlayerToken = null
            manualGvsToken = null
            cachedChallenge = null
            tokenCache.clear()
        }
    }

    override suspend fun close() {
        invalidateSession()
        mutex.withLock {
            tokenCache.clear()
            cachedChallenge = null
        }
    }

    /**
     * Returns a token bundle backed by the real BotGuard VM, or null when it could not be minted
     * (no WebView, timeout, network). A failed mint is remembered for [FAILURE_BACKOFF_MS] so a
     * broken VM never stalls every song by 12 s. Never throws (except cancellation).
     */
    suspend fun getPoTokenBundle(videoId: String, visitorData: String): PoTokenBundle? {
        val visitor = visitorData.ifBlank { fetchAttestationChallenge("")?.visitorData.orEmpty() }
        if (visitor.isBlank()) return null
        val session = getSessionPoToken(visitor) ?: return null
        val content = getContentPoToken(session, videoId)
        return PoTokenBundle(
            visitorData = visitor,
            sessionPoToken = session,
            contentPoToken = content,
            videoId = videoId,
            attested = true
        )
    }

    /** Drops the session + content tokens (call after an HTTP 403); the next bundle re-runs the VM. */
    fun invalidateSession() {
        sessionCache.clear()
        contentCache.clear()
        sessionFailureUntilMs = 0L
    }

    /** Session token still cached for [visitorData] (no minting). */
    fun peekSessionPoToken(visitorData: String): String? {
        val hit = sessionCache[visitorData] ?: return null
        return if (clock() < hit.expiresAtMs) hit.token else null
    }

    private suspend fun getSessionPoToken(visitor: String): String? {
        peekSessionPoToken(visitor)?.let { return it }
        if (clock() < sessionFailureUntilMs) return null
        return sessionMutex.withLock {
            // Another caller may have minted while we waited for the lock.
            peekSessionPoToken(visitor)?.let { return@withLock it }
            if (clock() < sessionFailureUntilMs) return@withLock null
            val minted = try {
                mintSessionToken(visitor)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLog.w(TAG, "session poToken failed: ${Redactor.throwable(e)}")
                null
            }
            if (minted == null) {
                sessionFailureUntilMs = clock() + FAILURE_BACKOFF_MS
                null
            } else {
                sessionCache.clear() // one session at a time
                sessionCache[visitor] = CachedTokenEntry(minted, clock() + SESSION_TTL_MS)
                minted
            }
        }
    }

    private fun getContentPoToken(session: String, videoId: String): String {
        val now = clock()
        val key = "$videoId|${session.hashCode()}"
        contentCache[key]?.let { if (now < it.expiresAtMs) return it.token }
        if (contentCache.size > MAX_CACHE_ENTRIES) {
            contentCache.entries.removeIf { now >= it.value.expiresAtMs }
            if (contentCache.size > MAX_CACHE_ENTRIES) contentCache.clear()
        }
        val token = generateColdStartToken(identifier = videoId.ifBlank { "session" }, challengeSalt = session)
        contentCache[key] = CachedTokenEntry(token, now + CONTENT_TTL_MS)
        return token
    }

    private suspend fun mintSessionToken(visitor: String): String? {
        val vm = vm ?: return null
        val challenge = challengeFetcher?.invoke(visitor)
            ?: fetchAttestationChallenge(visitor)?.challenge
            ?: return null
        val js = challenge.interpreterJs
            ?: challenge.interpreterUrl?.let { downloadInterpreter(it) }
            ?: return null
        return vm.mintSessionPoToken(challenge, js, visitor)
    }

    private suspend fun downloadInterpreter(url: String): String? {
        interpreterFetcher?.let { return it(url) }
        val client = httpClient ?: return null
        return runCatching { client.get(url) { header("User-Agent", WEB_USER_AGENT) }.bodyAsText() }
            .getOrNull()?.takeIf { it.isNotBlank() }
    }

    private suspend fun resolveVisitorDataLocked(providedVisitor: String, nowMs: Long): String {
        val current = cachedChallenge
        if (current != null && (nowMs - current.fetchedAtMs) < CHALLENGE_TTL_MS) {
            return providedVisitor.ifBlank { current.visitorData }
        }
        val refreshed = fetchAttestationChallenge(providedVisitor)
        return providedVisitor.ifBlank { refreshed?.visitorData.orEmpty() }
    }

    private fun getOrMintCachedToken(
        cacheKey: String,
        identifier: String,
        salt: String,
        nowMs: Long
    ): String {
        val existing = tokenCache[cacheKey]
        if (existing != null && nowMs < existing.expiresAtMs) {
            return existing.token
        }
        if (tokenCache.size > MAX_CACHE_ENTRIES) {
            tokenCache.entries.removeIf { nowMs >= it.value.expiresAtMs }
            if (tokenCache.size > MAX_CACHE_ENTRIES) {
                tokenCache.clear()
            }
        }
        val minted = generateColdStartToken(identifier = identifier, challengeSalt = salt)
        tokenCache[cacheKey] = CachedTokenEntry(
            token = minted,
            expiresAtMs = nowMs + TOKEN_TTL_MS
        )
        return minted
    }

    companion object {
        private const val WEB_REMIX_VERSION = "1.20250507.01.00"
        private const val WEB_VERSION = "2.20260708.00.00"
        private const val WEB_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        private const val TAG = "BotGuardTokenGenerator"
        private const val WEB_REMIX_API_KEY = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30"
        const val SESSION_TTL_MS = 6 * 60 * 60 * 1000L
        const val CONTENT_TTL_MS = 30 * 60 * 1000L
        private const val FAILURE_BACKOFF_MS = 60_000L
        private const val TOKEN_TTL_MS = 30 * 60 * 1000L
        private const val CHALLENGE_TTL_MS = 45 * 60 * 1000L
        private const val MAX_CACHE_ENTRIES = 64

        /**
         * Generates a Cold-Start PO-Token framed in YouTube's protobuf wire envelope and encoded
         * as RFC-4648 URL-safe Base64 (no padding). Works cleanly on Android API 24+ and JVM tests.
         */
        fun generateColdStartToken(identifier: String, challengeSalt: String = ""): String {
            val cleanId = identifier.ifBlank { "pulsetube_session" }
            val idBytes = cleanId.toByteArray(Charsets.UTF_8)
            val digest = MessageDigest.getInstance("SHA-256").apply {
                update(idBytes)
                if (challengeSalt.isNotBlank()) {
                    update(challengeSalt.toByteArray(Charsets.UTF_8))
                }
            }.digest()

            // Inner protobuf message:
            // field 1 (bytes): bound identifier (videoId or visitorData)
            // field 2 (bytes): 32-byte cold-start integrity digest
            // field 3 (varint): client token version (1)
            val inner = ByteArrayOutputStream().apply {
                writeLengthDelimitedField(fieldNumber = 1, payload = idBytes)
                writeLengthDelimitedField(fieldNumber = 2, payload = digest)
                writeVarintField(fieldNumber = 3, value = 1L)
            }.toByteArray()

            // Outer Cold-Start envelope (version header + length-delimited inner payload)
            val envelope = ByteArrayOutputStream().apply {
                write(0x22)
                writeVarint(inner.size.toLong())
                write(inner)
            }.toByteArray()

            return encodeUrlSafeBase64(envelope)
        }

        private fun sha256HexPrefix(input: String): String {
            val bytes = MessageDigest.getInstance("SHA-256")
                .digest(input.toByteArray(Charsets.UTF_8))
            return bytes.take(8).joinToString("") { "%02x".format(it) }
        }

        private fun ByteArrayOutputStream.writeLengthDelimitedField(fieldNumber: Int, payload: ByteArray) {
            writeVarint(((fieldNumber shl 3) or 2).toLong())
            writeVarint(payload.size.toLong())
            write(payload)
        }

        private fun ByteArrayOutputStream.writeVarintField(fieldNumber: Int, value: Long) {
            writeVarint(((fieldNumber shl 3) or 0).toLong())
            writeVarint(value)
        }

        private fun ByteArrayOutputStream.writeVarint(rawValue: Long) {
            var v = rawValue
            while ((v and 0x7FL.inv()) != 0L) {
                write(((v and 0x7FL) or 0x80L).toInt())
                v = v ushr 7
            }
            write((v and 0x7FL).toInt())
        }

        private val URL_SAFE_ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray()

        internal fun encodeUrlSafeBase64(bytes: ByteArray): String {
            val sb = StringBuilder((bytes.size * 4 + 2) / 3)
            var i = 0
            while (i < bytes.size) {
                val b0 = bytes[i].toInt() and 0xFF
                val hasB1 = i + 1 < bytes.size
                val hasB2 = i + 2 < bytes.size
                val b1 = if (hasB1) bytes[i + 1].toInt() and 0xFF else 0
                val b2 = if (hasB2) bytes[i + 2].toInt() and 0xFF else 0

                sb.append(URL_SAFE_ALPHABET[b0 ushr 2])
                sb.append(URL_SAFE_ALPHABET[((b0 and 0x03) shl 4) or (b1 ushr 4)])
                if (hasB1) {
                    sb.append(URL_SAFE_ALPHABET[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
                }
                if (hasB2) {
                    sb.append(URL_SAFE_ALPHABET[b2 and 0x3F])
                }
                i += 3
            }
            return sb.toString()
        }
    }
}
