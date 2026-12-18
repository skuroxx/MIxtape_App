package com.example.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class BoundedSingleFlightTest {
    private val flight = BoundedSingleFlight<String>(CoroutineScope(SupervisorJob() + Dispatchers.Default))

    @Test
    fun concurrentCallersForOneKeyShareOneRun() {
        val runs = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val results = arrayOfNulls<String>(2)
        val started = CountDownLatch(1)
        val first = thread { results[0] = flight.await("u", 5_000) { started.countDown(); runs.incrementAndGet(); gate.await(); "fresh" } }
        started.await()
        val second = thread { results[1] = flight.await("u", 5_000) { runs.incrementAndGet(); "other" } }
        Thread.sleep(100)
        gate.complete(Unit)
        first.join(); second.join()
        assertEquals(1, runs.get())
        assertEquals(listOf("fresh", "fresh"), results.toList())
    }

    @Test
    fun slowWorkReturnsNullAtTheBound() {
        val t0 = System.nanoTime()
        assertNull(flight.await("slow", 150) { delay(10_000); "late" })
        assertTrue((System.nanoTime() - t0) / 1_000_000 < 3_000)
    }

    @Test
    fun failingWorkReturnsNullAndTheKeyIsFreeAgain() {
        assertNull(flight.await("boom", 1_000) { error("x") })
        assertEquals("ok", flight.await("boom", 1_000) { "ok" })
    }

    @Test
    fun interruptedCallerStopsWaitingAndKeepsTheFlag() {
        var result: String? = "unset"
        var flagKept = false
        val t = thread { result = flight.await("int", 10_000) { delay(10_000); "late" }; flagKept = Thread.currentThread().isInterrupted }
        Thread.sleep(150)
        t.interrupt()
        t.join(3_000)
        assertNull(result)
        assertTrue(flagKept)
    }
}
