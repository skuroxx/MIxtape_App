package com.example.data.pipepipe

import okhttp3.Call
import java.util.concurrent.ConcurrentHashMap

/**
 * The HTTP calls of ONE PipePipe extraction. PipePipe's blocking `StreamInfo.getInfo` cannot be interrupted, and a
 * coroutine that is cancelled around it (ModuleManager's hedge, or a skipped track) only notices once it returns. This
 * scope lets the caller abort the network work instead: [cancel] cancels every registered call, so the blocked thread
 * fails fast with an IOException, and any call registered after that is cancelled on arrival.
 */
internal class PipePipeCallScope {
    private val calls = ConcurrentHashMap.newKeySet<Call>()

    @Volatile
    var isCancelled: Boolean = false
        private set

    fun register(call: Call) {
        calls.add(call)
        // cancel() may have run between the caller's check and add(): close that gap
        if (isCancelled) call.cancel()
    }

    fun unregister(call: Call) {
        calls.remove(call)
    }

    fun cancel() {
        isCancelled = true
        calls.toList().forEach { it.cancel() }
    }

    internal fun activeCallCount(): Int = calls.size
}
