package com.example.player

import android.app.Application
import com.example.data.innertube.InnerTubeRepository
import com.example.data.local.PreferencesRepository
import com.example.data.local.PulseDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App-wide singletons. The player controller must outlive the Activity: when the screen is closed the music keeps
 * playing from the foreground service, and the next song, Next / Previous from the notification and the lock screen
 * are all decided by the controller, so it cannot die with the UI.
 */
object PulseServices {
    @Volatile private var preferencesInstance: PreferencesRepository? = null
    @Volatile private var repositoryInstance: InnerTubeRepository? = null
    @Volatile private var controllerInstance: PulsePlayerController? = null
    private val _controllerFlow = MutableStateFlow<PulsePlayerController?>(null)
    val controllerFlow: StateFlow<PulsePlayerController?> = _controllerFlow.asStateFlow()

    fun preferences(app: Application): PreferencesRepository =
        preferencesInstance ?: synchronized(this) {
            preferencesInstance ?: PreferencesRepository(app).also { preferencesInstance = it }
        }

    fun repository(app: Application): InnerTubeRepository =
        repositoryInstance ?: synchronized(this) {
            repositoryInstance ?: InnerTubeRepository(
                app, PulseDatabase.getInstance(app).musicDao(), preferences(app)
            ).also { repositoryInstance = it }
        }

    fun hasController(): Boolean = controllerInstance != null

    /** Tests: use [controller] (built with PulsePlayerController.createForTest) instead of the real, service-bound one. */
    internal fun installControllerForTest(controller: PulsePlayerController) {
        synchronized(this) {
            controllerInstance = controller
            _controllerFlow.value = controller
        }
    }

    /** Tests: forget every singleton, as if the process had just started. */
    internal fun resetForTest() {
        synchronized(this) {
            preferencesInstance = null
            repositoryInstance = null
            controllerInstance = null
            _controllerFlow.value = null
        }
    }

    fun playerController(app: Application): PulsePlayerController =
        controllerInstance ?: synchronized(this) {
            controllerInstance ?: PulsePlayerController(app, repository(app)).also {
                controllerInstance = it
                _controllerFlow.value = it
                com.example.data.stats.startListenRecording(app, it.playbackState, repository(app), preferences(app))
            }
        }
}
