package com.example.net

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/**
 * One hardened network stack shared by everything that talks to YouTube / Spotify / lyrics / artwork / the player.
 *
 *  - [ResilientDns]: system DNS first; if it fails ("Unable to resolve host ... No address associated with
 *    hostname") fall back to the last good answer, then to DNS-over-HTTPS (Cloudflare, then Google, reached by
 *    IP so no DNS is needed to reach them). IPv4 is tried before IPv6, so a broken IPv6 route never stalls a connect.
 *  - [RetryInterceptor]: connection-level failures (DNS, refused, timeout, TLS hiccup, dropped socket) are retried
 *    with a short backoff before an error ever reaches the caller.
 *  - [onNetworkChanged]: drops pooled sockets and cached DNS when the device switches network, so nothing keeps
 *    talking over a dead Wi-Fi / mobile connection.
 */
object NetworkResilience {

    internal const val MAX_IDLE_CONNECTIONS = 8
    internal const val KEEP_ALIVE_MINUTES = 3L
    internal const val MAX_REQUESTS = 64
    internal const val MAX_REQUESTS_PER_HOST = 10

    val dns: ResilientDns = ResilientDns()

    private val base: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = MAX_REQUESTS
            maxRequestsPerHost = MAX_REQUESTS_PER_HOST
        }
        val pool = ConnectionPool(MAX_IDLE_CONNECTIONS, KEEP_ALIVE_MINUTES, TimeUnit.MINUTES)
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(pool)
            .dns(dns)
            .retryOnConnectionFailure(true)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor(OfflineModeInterceptor())
            .addInterceptor(RetryInterceptor())
            .build()
    }

    /** Shared client for long-lived media streams: no overall call timeout. Derive from it with newBuilder(). */
    val streamClient: OkHttpClient get() = base

    /** Shared client for API calls (InnerTube, Spotify, lyrics, artwork): one call may not take longer than [callTimeoutSec]. */
    fun apiClient(callTimeoutSec: Long = 30): OkHttpClient =
        base.newBuilder().callTimeout(callTimeoutSec, TimeUnit.SECONDS).build()

    /** A builder pre-wired with DNS fallback + retries, for callers that want their own timeouts. */
    fun newBuilder(): OkHttpClient.Builder = base.newBuilder()

    fun onNetworkChanged() {
        dns.clearCache()
        runCatching { base.connectionPool.evictAll() }
    }

    fun isRetryable(e: IOException): Boolean = when (e) {
        is UnknownHostException, is ConnectException, is SocketTimeoutException, is SSLException -> true
        else -> {
            val m = e.message.orEmpty()
            m.contains("unexpected end of stream", true) || m.contains("connection reset", true) ||
                m.contains("connection abort", true) || m.contains("software caused", true) ||
                m.contains("broken pipe", true) || m.contains("stream was reset", true) ||
                m.contains("timeout", true) || m.contains("failed to connect", true)
        }
    }
}

class RetryInterceptor(
    private val maxRetries: Int = 2,
    private val backoffMs: LongArray = longArrayOf(300, 900)
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request: Request = chain.request()
        var attempt = 0
        var last: IOException? = null
        while (attempt <= maxRetries) {
            if (chain.call().isCanceled()) throw IOException("Canceled")
            try {
                return chain.proceed(request)
            } catch (e: IOException) {
                last = e
                // A one-shot body cannot be sent twice; everything else here is a query, safe to repeat.
                if (request.body?.isOneShot() == true || !NetworkResilience.isRetryable(e) || attempt == maxRetries) throw e
                try {
                    Thread.sleep(backoffMs.getOrElse(attempt) { 1_500L })
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw e
                }
                attempt++
            }
        }
        throw last ?: IOException("network error")
    }
}

class ResilientDns(
    private val system: Dns = Dns.SYSTEM,
    private val staleTtlMs: Long = 6L * 3600 * 1000
) : Dns {

    private class Entry(val addresses: List<InetAddress>, val at: Long, val viaDoh: Boolean = false, val vpn: Boolean = false)

    @Volatile private var vpnCheckedAt = 0L
    @Volatile private var vpnCached = false

    /** Cached for 10 s: enumerating interfaces is slow on some OEM ROMs and lookup() runs per connection. */
    private fun vpnActive(): Boolean {
        val now = System.currentTimeMillis()
        if (now - vpnCheckedAt < VPN_CHECK_TTL_MS) return vpnCached
        return runCatching {
            java.net.NetworkInterface.getNetworkInterfaces()?.asSequence()?.any { i ->
                i.isUp && (listOf("tun", "ppp", "p2p", "wg", "ipsec").any { i.name.startsWith(it, true) } || i.name.contains("vpn", true))
            } == true
        }.getOrDefault(false).also { vpnCached = it; vpnCheckedAt = now }
    }

    private val cache = ConcurrentHashMap<String, Entry>()

    private val dohClient: OkHttpClient by lazy {
        // Deliberately NOT using this Dns: DoH servers are addressed by IP literal.
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val key = hostname.lowercase()
        var failure: UnknownHostException? = null
        val vpn = vpnActive()

        // 0. A recent DoH answer: skip the sequential system-then-DoH chain (up to ~10 s per connection on flaky carrier DNS).
        // Never reused across a VPN toggle, which changes routing.
        cache[key]?.takeIf { it.viaDoh && it.vpn == vpn && System.currentTimeMillis() - it.at < ANSWER_TTL_MS }
            ?.let { return it.addresses }

        // 1. System resolver (two quick tries: mobile radios often fail the very first lookup after waking).
        for (attempt in 0..1) {
            try {
                val found = ordered(system.lookup(hostname), vpn)
                if (found.isNotEmpty()) { cache[key] = Entry(found, System.currentTimeMillis(), vpn = vpn); return found }
            } catch (e: UnknownHostException) {
                failure = e
            }
            if (attempt == 0) try {
                Thread.sleep(150)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
        }

        // 2. DNS-over-HTTPS.
        for (endpoint in DOH_ENDPOINTS) {
            val found = runCatching { dohLookup(endpoint, hostname, vpn) }.getOrNull().orEmpty()
            if (found.isNotEmpty()) { cache[key] = Entry(found, System.currentTimeMillis(), viaDoh = true, vpn = vpn); return found }
        }

        // 3. Last known good answer (addresses rarely change; better than failing outright).
        cache[key]?.takeIf { System.currentTimeMillis() - it.at < staleTtlMs }?.let { return it.addresses }

        throw failure ?: UnknownHostException("Unable to resolve host \"$hostname\"")
    }

    fun clearCache() = cache.clear()

    /** IPv4 first, except on a VPN where the system / tunnel ordering is kept so its routes are honoured. */
    private fun ordered(list: List<InetAddress>, vpn: Boolean = false): List<InetAddress> =
        if (vpn) list else list.sortedBy { if (it.address.size == 4) 0 else 1 }

    private fun dohLookup(endpoint: String, hostname: String, vpn: Boolean = false): List<InetAddress> {
        val out = ArrayList<InetAddress>()
        for (type in listOf("A", "AAAA")) {
            // AAAA only when there is no IPv4 answer (or on a VPN): off a VPN IPv4 is sorted first anyway.
            if (type == "AAAA" && !vpn && out.any { it.address.size == 4 }) continue
            val url = okhttp3.HttpUrl.Builder().scheme("https").host(endpoint.substringBefore('/'))
                .encodedPath("/" + endpoint.substringAfter('/', "")).addQueryParameter("name", hostname)
                .addQueryParameter("type", type).build()
            val req = Request.Builder().url(url).header("Accept", "application/dns-json").build()
            dohClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val answers = JSONObject(resp.body?.string().orEmpty()).optJSONArray("Answer") ?: return@use
                for (i in 0 until answers.length()) {
                    val a = answers.optJSONObject(i) ?: continue
                    val t = a.optInt("type")
                    if (t == 1 || t == 28) {
                        val data = a.optString("data")
                        // IP literal only; getByName never hits DNS for these.
                        if (data.isNotBlank() && (data.all { c -> c.isDigit() || c == '.' } || data.contains(':'))) {
                            runCatching { InetAddress.getByName(data) }.getOrNull()?.let(out::add)
                        }
                    }
                }
            }
        }
        return ordered(out, vpn)
    }

    private companion object {
        const val ANSWER_TTL_MS = 60_000L
        const val VPN_CHECK_TTL_MS = 10_000L
        // host + path, reached by IP literal (their certificates carry IP SANs).
        val DOH_ENDPOINTS = listOf("1.1.1.1/dns-query", "8.8.8.8/resolve", "1.0.0.1/dns-query", "8.8.4.4/resolve")
    }
}
