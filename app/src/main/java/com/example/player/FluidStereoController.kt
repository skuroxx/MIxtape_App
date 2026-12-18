package com.example.player

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.example.data.model.FluidStereoIntensity
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Motion-reactive stereo panning controller for Fluid Stereo.
 *
 * - Uses [Sensor.TYPE_ROTATION_VECTOR] (fused gyro + accelerometer + magnetometer) for stable,
 *   drift-free orientation.
 * - Computes orientation via [SensorManager.getRotationMatrixFromVector] and
 *   [SensorManager.getOrientation], taking `orientation[0]` (azimuth) relative to the starting
 *   heading and normalizing to -1..1.
 * - Applies exponential smoothing (`newPan = oldPan + alpha * (targetPan - oldPan)`) scaled by
 *   [FluidStereoIntensity.maxPan] (Subtle = ±0.3, Medium = ±0.6, Strong = ±1.0).
 * - Automatically unregisters the sensor listener when music pauses/stops or the feature is
 *   turned off to conserve battery.
 */
class FluidStereoController(
    context: Context,
    private val onPanUpdated: (Float) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotationSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)

    private var isRegistered = false
    private var hasReference = false
    private var referenceAzimuthRad = 0.0
    private var smoothedPan = 0f
    private var currentIntensity: FluidStereoIntensity = FluidStereoIntensity.MEDIUM

    val isSupported: Boolean
        get() = rotationSensor != null

    fun updateState(
        enabled: Boolean,
        isPlaying: Boolean,
        intensity: FluidStereoIntensity
    ) {
        currentIntensity = intensity
        val shouldListen = enabled && isPlaying && rotationSensor != null
        if (shouldListen) {
            if (!isRegistered) {
                hasReference = false
                smoothedPan = 0f
                onPanUpdated(0f)
                val registered = runCatching {
                    sensorManager?.registerListener(
                        this,
                        rotationSensor,
                        SensorManager.SENSOR_DELAY_UI
                    ) == true
                }.getOrDefault(false)
                isRegistered = registered
            }
        } else {
            stopListening()
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return

        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientation)

        val azimuthRad = orientation[0].toDouble()
        if (!hasReference) {
            referenceAzimuthRad = azimuthRad
            hasReference = true
            return
        }

        // Shortest signed angular difference in [-PI, PI]
        val deltaRad = atan2(
            sin(azimuthRad - referenceAzimuthRad),
            cos(azimuthRad - referenceAzimuthRad)
        )

        // Normalize ±60 degrees (PI / 3 rad) to [-1, 1]
        val normalizedTarget = (deltaRad / MAX_TILT_RAD).toFloat().coerceIn(-1f, 1f)

        // Exponential low-pass filter for fluid glide
        smoothedPan += SMOOTHING_ALPHA * (normalizedTarget - smoothedPan)

        // Scale final pan range by intensity (Subtle = ±0.3, Medium = ±0.6, Strong = ±1.0)
        val scaledPan = (smoothedPan * currentIntensity.maxPan).coerceIn(-1f, 1f)
        onPanUpdated(scaledPan)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun stopListening() {
        if (isRegistered) {
            runCatching { sensorManager?.unregisterListener(this) }
            isRegistered = false
        }
        hasReference = false
        smoothedPan = 0f
        onPanUpdated(0f)
    }

    fun release() {
        stopListening()
    }

    companion object {
        private const val SMOOTHING_ALPHA = 0.15f
        private const val MAX_TILT_RAD = PI / 3.0 // 60 degrees full pan travel

        fun isSupported(context: Context): Boolean {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            return sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null
        }
    }
}
