package com.example.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

class MainThreadStallReportTest {

    private fun frame(cls: String, method: String) = StackTraceElement(cls, method, "F.kt", 1)

    private val stack = arrayOf(
        frame("android.os.MessageQueue", "nativePollOnce"),
        frame("com.example.player.PulsePlayerController", "refresh"),
        frame("com.example.MainActivity", "onStop"),
    )

    @Test
    fun exceptionCarriesMainThreadStackAndDuration() {
        val error = MainThreadStallException(5026, stack)
        assertEquals(stack.toList(), error.stackTrace.toList())
        assertEquals(5026L, error.stalledMillis)
        assertEquals("Main thread stalled for 5026ms", error.message)
    }

    @Test
    fun fingerprintUsesFirstAppFrame() {
        assertEquals(
            listOf("main-thread-stall", "com.example.player.PulsePlayerController.refresh"),
            MainThreadStallReport.fingerprint(stack),
        )
    }

    @Test
    fun fingerprintSkipsWatchdogFrames() {
        val withWatchdog = arrayOf(frame("com.example.diagnostics.AnrWatchdog", "watch")) + stack
        assertEquals(
            "com.example.player.PulsePlayerController.refresh",
            MainThreadStallReport.fingerprint(withWatchdog)[1],
        )
    }

    @Test
    fun fingerprintFallsBackToTopFrameWithoutAppCode() {
        val frameworkOnly = arrayOf(frame("android.os.Binder", "transact"))
        assertEquals("android.os.Binder.transact", MainThreadStallReport.fingerprint(frameworkOnly)[1])
        assertEquals("unknown", MainThreadStallReport.fingerprint(emptyArray())[1])
    }
}
