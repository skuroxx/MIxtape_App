package com.example.data.atmos

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class AtmosProviderInFlightTest {

    private fun client(requests: AtomicInteger, firstGate: CountDownLatch) = OkHttpClient.Builder()
        .addInterceptor { chain ->
            // The first request stays in flight until released; every later one answers "no stream" at once.
            if (requests.incrementAndGet() == 1) firstGate.await(5, TimeUnit.SECONDS)
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(404)
                .message("Not Found")
                .body("".toResponseBody(null))
                .build()
        }
        .build()

    /**
     * BUG-04: the shared fetch must survive its first caller being cancelled. A waiter reuses it, so there is exactly
     * one request and no refetch.
     */
    @Test
    fun cancelledFirstCaller_waiterReusesTheSameFetch() = runBlocking {
        val config = AtmosConfig.from(true, "https://addon.example/")!!
        repeat(50) { i ->
            val requests = AtomicInteger(0)
            val gate = CountDownLatch(1)
            val provider = AtmosProvider(client = client(requests, gate))

            val first = launch(Dispatchers.Default) { provider.resolve("dQw4w9WgXcQ", config) }
            withTimeout(5_000) { while (requests.get() < 1) delay(2) }
            val waiter = async(Dispatchers.Default) { provider.resolve("dQw4w9WgXcQ", config) }
            delay(30)
            first.cancelAndJoin()
            gate.countDown()
            withTimeout(5_000) { waiter.await() }

            assertEquals("iteration $i: one shared fetch, no refetch", 1, requests.get())
        }
    }

    /** When every caller has left nobody wants the fetch: it is dropped, and the next caller starts a fresh one. */
    @Test
    fun allCallersCancelled_nextCallerStartsAFreshFetch() = runBlocking {
        val config = AtmosConfig.from(true, "https://addon.example/")!!
        val requests = AtomicInteger(0)
        val gate = CountDownLatch(1)
        val provider = AtmosProvider(client = client(requests, gate))

        val only = launch(Dispatchers.Default) { provider.resolve("dQw4w9WgXcQ", config) }
        withTimeout(5_000) { while (requests.get() < 1) delay(2) }
        only.cancelAndJoin()

        withTimeout(5_000) { provider.resolve("dQw4w9WgXcQ", config) }
        gate.countDown()
        assertEquals(2, requests.get())
    }
}
