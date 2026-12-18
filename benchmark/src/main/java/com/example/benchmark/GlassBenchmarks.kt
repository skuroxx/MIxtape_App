package com.example.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * UNVERIFIED: written without an Android SDK, never compiled or run. Selectors marked TODO depend on UI text that
 * must be checked on a device. Run against the "minified" build type (release-like), never debug.
 *
 * Preconditions for the player scenarios: signed in, and a track already playing so the mini player is on screen.
 */
@RunWith(AndroidJUnit4::class)
class GlassBenchmarks {
    @get:Rule
    val rule = MacrobenchmarkRule()

    private val device: UiDevice = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    private fun run(
        compilation: CompilationMode = CompilationMode.Partial(),
        setup: androidx.benchmark.macro.MacrobenchmarkScope.() -> Unit = { pressHome(); startActivityAndWait() },
        measure: androidx.benchmark.macro.MacrobenchmarkScope.() -> Unit
    ) = rule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = compilation,
        iterations = 10,
        startupMode = StartupMode.WARM,
        setupBlock = setup,
        measureBlock = measure
    )

    private fun androidx.benchmark.macro.MacrobenchmarkScope.flingFirstScrollable(times: Int = 4) {
        val list = device.findObject(By.scrollable(true)) ?: return
        list.setGestureMargin(device.displayWidth / 5)
        repeat(times) { list.fling(Direction.DOWN); device.waitForIdle() }
        repeat(times) { list.fling(Direction.UP); device.waitForIdle() }
    }

    /** (a) Home list. Library / Search: same body after tapping their tab (TODO tab labels). */
    @Test fun homeScroll() = run { flingFirstScrollable() }

    @Test fun libraryScroll() = run {
        device.findObject(By.desc("Library"))?.click() // TODO verify the nav item's content description
        device.waitForIdle()
        flingFirstScrollable()
    }

    @Test fun searchScroll() = run {
        device.findObject(By.desc("Search"))?.click() // TODO verify
        device.waitForIdle()
        flingFirstScrollable()
    }

    /** (b) Open and close the full player: swipe up on the mini player, then swipe down. Coordinates are relative. */
    @Test fun playerOpenClose() = run {
        val w = device.displayWidth
        val h = device.displayHeight
        // TODO: mini player sits above the dock; adjust y after looking at a screenshot of the target device.
        val miniY = (h * 0.86f).toInt()
        repeat(3) {
            device.swipe(w / 2, miniY, w / 2, (h * 0.2f).toInt(), 20)
            device.waitForIdle()
            device.swipe(w / 2, (h * 0.3f).toInt(), w / 2, (h * 0.9f).toInt(), 20)
            device.waitForIdle()
        }
    }

    /** (d) Switch tabs. */
    @Test fun tabSwitch() = run {
        val labels = listOf("Home", "Search", "Library") // TODO verify against the dock's content descriptions
        repeat(3) { labels.forEach { device.findObject(By.desc(it))?.click(); device.waitForIdle() } }
    }

    /** (e) Skip five times quickly. TODO: content description of the mini player's skip button. */
    @Test fun skipFiveTimes() = run {
        repeat(5) { device.findObject(By.desc("Next"))?.click() }
        device.waitForIdle()
    }

    /** (c) Queue / sheet open and close: TODO, needs the selector of the queue handle once seen on a device. */

    /** First-use shader / RenderEffect jank: no compilation at all, cold start, first player open. */
    @Test fun firstPlayerOpenNoCompilation() = run(
        compilation = CompilationMode.None(),
        setup = { pressHome(); startActivityAndWait() }
    ) {
        val w = device.displayWidth
        val h = device.displayHeight
        device.swipe(w / 2, (h * 0.86f).toInt(), w / 2, (h * 0.2f).toInt(), 20)
        device.waitForIdle()
    }

    private companion object {
        const val TARGET_PACKAGE = "com.aistudio.pulsetube.xkrvnm"
    }
}
