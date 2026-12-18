package com.example.data.pipepipe

import okhttp3.Call
import okhttp3.Callback
import okhttp3.EventListener
import okhttp3.Request
import okhttp3.Response
import okio.Timeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.reflect.KClass

class PipePipeCallScopeTest {

    private class FakeCall : Call {
        @Volatile var cancelled = false
        override fun request(): Request = Request.Builder().url("https://example.com/").build()
        override fun execute(): Response = throw UnsupportedOperationException()
        override fun enqueue(responseCallback: Callback) = throw UnsupportedOperationException()
        override fun cancel() { cancelled = true }
        override fun isExecuted() = false
        override fun isCanceled() = cancelled
        override fun timeout(): Timeout = Timeout.NONE
        override fun clone(): Call = FakeCall()
        override fun addEventListener(eventListener: EventListener) {}
        override fun <T : Any> tag(type: KClass<T>): T? = null
        override fun <T> tag(type: Class<out T>): T? = null
        override fun <T : Any> tag(type: KClass<T>, computeIfAbsent: () -> T): T = computeIfAbsent()
        override fun <T : Any> tag(type: Class<T>, computeIfAbsent: () -> T): T = computeIfAbsent()
    }

    @Test fun cancelAbortsEveryRegisteredCall() {
        val scope = PipePipeCallScope()
        val a = FakeCall(); val b = FakeCall()
        scope.register(a); scope.register(b)
        assertFalse(a.cancelled)
        scope.cancel()
        assertTrue(a.cancelled && b.cancelled)
        assertTrue(scope.isCancelled)
    }

    @Test fun callRegisteredAfterCancelIsCancelledOnArrival() {
        val scope = PipePipeCallScope()
        scope.cancel()
        val late = FakeCall()
        scope.register(late)
        assertTrue(late.cancelled)
    }

    @Test fun finishedCallsAreNotCancelledLater() {
        val scope = PipePipeCallScope()
        val done = FakeCall(); val running = FakeCall()
        scope.register(done); scope.register(running)
        scope.unregister(done)
        assertEquals(1, scope.activeCallCount())
        scope.cancel()
        assertFalse(done.cancelled)
        assertTrue(running.cancelled)
    }
}
