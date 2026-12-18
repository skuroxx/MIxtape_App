package com.example.player

import android.os.Looper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * Like [runCatching], but a [CancellationException] is rethrown instead of being captured. Plain runCatching inside a
 * coroutine swallows cancellation, so the cancelled work carries on with its next step as if nothing happened.
 */
internal inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

/**
 * Runs [block] synchronously on the main thread.
 * If already on the main thread, [block] is executed directly without thread switching.
 * If called from a background thread, it uses [runBlocking] with [Dispatchers.Main.immediate] to safely access UI/player state on the main thread.
 */
internal inline fun <T> runOnMainSync(crossinline block: () -> T): T {
    return if (Looper.myLooper() == Looper.getMainLooper()) {
        block()
    } else {
        runBlocking(Dispatchers.Main.immediate) {
            block()
        }
    }
}

