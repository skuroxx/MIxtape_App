package com.example.net

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class OfflineModeTest {

    @After
    fun reset() = OfflineMode.set(false)

    private fun clientCountingNetworkHits(hits: IntArray): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(OfflineModeInterceptor())
            .addInterceptor(RetryInterceptor(maxRetries = 2, backoffMs = longArrayOf(0, 0)))
            .addInterceptor { chain ->
                hits[0]++
                Response.Builder()
                    .request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("ok".toResponseBody("text/plain".toMediaType())).build()
            }
            .build()

    @Test
    fun offModeLetsRequestsThrough() {
        val hits = intArrayOf(0)
        clientCountingNetworkHits(hits).newCall(Request.Builder().url("https://example.com/").build()).execute().close()
        assertEquals(1, hits[0])
    }

    @Test
    fun onModeBlocksBeforeAnyNetworkWorkAndIsNeverRetried() {
        OfflineMode.set(true)
        val hits = intArrayOf(0)
        try {
            clientCountingNetworkHits(hits).newCall(Request.Builder().url("https://example.com/").build()).execute().close()
            fail("request should have been refused")
        } catch (e: OfflineModeException) {
            // expected
        }
        assertEquals(0, hits[0])
    }

    @Test
    fun blockedErrorIsNotClassifiedAsRetryable() {
        assertFalse(NetworkResilience.isRetryable(OfflineModeException()))
    }

    @Test
    fun sharedClientsInheritTheGate() {
        OfflineMode.set(true)
        for (client in listOf(NetworkResilience.streamClient, NetworkResilience.apiClient(5), NetworkResilience.newBuilder().build())) {
            assertTrue(client.interceptors.any { it is OfflineModeInterceptor })
            try {
                client.newCall(Request.Builder().url("https://example.com/").build()).execute().close()
                fail("shared client reached the network in offline mode")
            } catch (_: OfflineModeException) {
            }
        }
    }
}
