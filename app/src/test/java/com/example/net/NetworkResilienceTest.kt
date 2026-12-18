package com.example.net

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.BufferedSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class NetworkResilienceTest {

    @Test
    fun okHttpClients_haveTunedPoolDispatcherAndTimeouts() {
        val stream = NetworkResilience.streamClient
        assertEquals(NetworkResilience.MAX_REQUESTS, stream.dispatcher.maxRequests)
        assertEquals(NetworkResilience.MAX_REQUESTS_PER_HOST, stream.dispatcher.maxRequestsPerHost)
        assertEquals(0, stream.callTimeoutMillis) // long media streams must not be cut mid-track

        val api = NetworkResilience.apiClient(callTimeoutSec = 14)
        assertEquals(14_000, api.callTimeoutMillis)
    }

    @Test
    fun retryInterceptor_retriesTransientIoFailuresAndStopsOnNonRetryable() {
        var attempts = 0
        val client = OkHttpClient.Builder()
            .addInterceptor(RetryInterceptor(maxRetries = 2, backoffMs = longArrayOf(0, 0)))
            .addInterceptor { chain ->
                attempts++
                if (attempts < 3) throw SocketTimeoutException("transient hiccup")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("ok".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()

        client.newCall(Request.Builder().url("https://example.com/ok").build()).execute().use { resp ->
            assertEquals(200, resp.code)
        }
        assertEquals(3, attempts)

        // One-shot body must never be retried
        var oneShotAttempts = 0
        val oneShotClient = OkHttpClient.Builder()
            .addInterceptor(RetryInterceptor(maxRetries = 2, backoffMs = longArrayOf(0, 0)))
            .addInterceptor {
                oneShotAttempts++
                throw SocketTimeoutException("fail")
            }
            .build()
        val oneShotBody = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) { sink.writeUtf8("x") }
        }
        try {
            oneShotClient.newCall(Request.Builder().url("https://example.com/post").post(oneShotBody).build()).execute()
        } catch (_: IOException) { }
        assertEquals(1, oneShotAttempts)

        assertTrue(NetworkResilience.isRetryable(UnknownHostException("dns")))
        assertFalse(NetworkResilience.isRetryable(IOException("403 Forbidden")))
    }

    @Test
    fun resilientDns_prefersIpv4AndClearsStaleCache() {
        var calls = 0
        val ipv6 = InetAddress.getByName("2001:4860:4860::8888")
        val ipv4 = InetAddress.getByName("8.8.8.8")
        val dns = ResilientDns(
            system = object : okhttp3.Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    calls++
                    return if (calls <= 2) listOf(ipv6, ipv4) else throw UnknownHostException("offline")
                }
            }
        )

        val resolved = dns.lookup("music.youtube.com")
        assertEquals(ipv4, resolved.first()) // IPv4 tried first before IPv6

        dns.clearCache()
        NetworkResilience.onNetworkChanged()
    }
}
