package com.example.data.model

import androidx.compose.runtime.Immutable

enum class FluidStereoIntensity(
    val label: String,
    val maxPan: Float
) {
    SUBTLE("Subtle", 0.3f),
    MEDIUM("Medium", 0.6f),
    STRONG("Strong", 1.0f);

    companion object {
        fun fromName(name: String?): FluidStereoIntensity =
            entries.firstOrNull { it.name == name } ?: MEDIUM
    }
}

/**
 * How Fluid Stereo moves the sound.
 * - [FLUID_3D]: default. The mix flows around the listener on a smooth, organic path. No sensor needed.
 * - [TILT_MOTION]: the original behaviour: left / right panning driven by the phone's rotation sensor.
 */
enum class FluidStereoMode(
    val label: String,
    val tagline: String,
    val needsSensor: Boolean
) {
    FLUID_3D("3D Fluid", "Default. Sound flows around your head. No gyro needed.", false),
    TILT_MOTION("Tilt Motion", "Pans left and right as you tilt your phone.", true);

    companion object {
        fun fromName(name: String?): FluidStereoMode =
            entries.firstOrNull { it.name == name } ?: FLUID_3D
    }
}

enum class SkullCrusherIntensity(
    val label: String,
    val bassStrength: Short,
    val defaultLevel: Float
) {
    MILD("Mild", 250, 0.35f),
    HEAVY("Heavy", 450, 0.65f),
    MAXIMUM("MAXIMUM", 650, 1.0f);

    companion object {
        fun fromName(name: String?): SkullCrusherIntensity =
            entries.firstOrNull { it.name == name } ?: HEAVY

        fun nearestForLevel(level: Float): SkullCrusherIntensity = when {
            level < 0.50f -> MILD
            level < 0.85f -> HEAVY
            else -> MAXIMUM
        }
    }
}

@Immutable
data class ExperimentalSettings(
    val masterEnabled: Boolean = false,
    // Fluid Stereo (Motion-Reactive Panning)
    val fluidStereoEnabled: Boolean = false,
    val fluidStereoIntensity: FluidStereoIntensity = FluidStereoIntensity.MEDIUM,
    val fluidStereoMode: FluidStereoMode = FluidStereoMode.FLUID_3D,
    /** 0f = slow drift, 1f = fast swirl (3D Fluid mode only). */
    val fluidFlowSpeed: Float = 0.5f,
    val fluidStereoWarningAck: Boolean = false,
    // 3D Spatial Audio
    val spatialAudioEnabled: Boolean = false,
    val spatialWidth: Float = 0.65f,
    val spatialAudioWarningAck: Boolean = false,
    // Skull Crusher
    val skullCrusherEnabled: Boolean = false,
    val skullCrusherIntensity: SkullCrusherIntensity = SkullCrusherIntensity.HEAVY,
    val skullCrusherBassLevel: Float = 0.65f,
    val skullCrusherWarningAck: Boolean = false
) {
    val isFluidStereoActive: Boolean get() = masterEnabled && fluidStereoEnabled
    val isFluid3dActive: Boolean get() = isFluidStereoActive && fluidStereoMode == FluidStereoMode.FLUID_3D
    val isFluidTiltActive: Boolean get() = isFluidStereoActive && fluidStereoMode == FluidStereoMode.TILT_MOTION
    val isSpatialAudioActive: Boolean get() = masterEnabled && spatialAudioEnabled
    val isSkullCrusherActive: Boolean get() = masterEnabled && skullCrusherEnabled

    val activeFeatureCount: Int
        get() {
            if (!masterEnabled) return 0
            var count = 0
            if (fluidStereoEnabled) count++
            if (spatialAudioEnabled) count++
            if (skullCrusherEnabled) count++
            return count
        }
}
