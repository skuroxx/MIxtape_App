package com.example.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * For code that must block a loader thread on suspend work (a refused stream URL being re-resolved).
 *
 * - Callers asking for the same [key] while it is in flight share ONE run, so two decks or a chunk retry plus the
 *   interceptor never mint tokens against each other.
 * - The wait is bounded by [timeoutMs]; the caller gets null instead of waiting longer.
 * - The work runs on [scope], not on the caller: an interrupted caller (the player cancelled the load, e.g. a seek)
 *   stops waiting at once and keeps its interrupt flag, while the run finishes in the background.
 */
internal class BoundedSingleFlight<T : Any>(private val scope: CoroutineScope) {
    private val flights = ConcurrentHashMap<String, Deferred<T?>>()

    fun await(key: String, timeoutMs: Long, work: suspend () -> T?): T? {
        val mine = scope.async(start = CoroutineStart.LAZY) {
            try {
                withTimeoutOrNull(timeoutMs) {
                    try { work() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                }
            } finally {
                flights.remove(key, coroutineContext[Job])
            }
        }
        val flight = flights.putIfAbsent(key, mine) ?: mine.also { it.start() }
        if (flight !== mine) mine.cancel()
        return try {
            runBlocking { flight.await() }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }
    }
}
