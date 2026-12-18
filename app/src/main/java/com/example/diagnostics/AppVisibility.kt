package com.example.diagnostics

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Process-wide "is any Mixtape screen on display" flag, fed into [SessionMarker] so an unclean end can be told apart:
 * killed while idle in the background (routine) vs killed while the UI was up. Started-activity counting survives
 * configuration changes (the new instance starts before the old one stops).
 */
object AppVisibility {
    private val startedActivities = AtomicInteger(0)
    private val installed = AtomicBoolean(false)

    val isVisible: Boolean get() = startedActivities.get() > 0

    fun install(application: Application) {
        if (!installed.compareAndSet(false, true)) return
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivities.incrementAndGet()
                SessionMarker.noteActivity(application, uiVisible = true)
            }

            override fun onActivityStopped(activity: Activity) {
                // Never go negative if a callback is ever missed.
                val left = startedActivities.updateAndGet { (it - 1).coerceAtLeast(0) }
                if (left == 0) SessionMarker.noteActivity(application, uiVisible = false)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}
