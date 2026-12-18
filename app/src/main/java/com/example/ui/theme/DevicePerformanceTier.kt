package com.example.ui.theme

import android.app.ActivityManager
import android.content.Context
import android.opengl.GLES10
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Runtime GPU / memory capability tier used to keep frame times under 8 ms across both
 * 2-4 GB low-RAM / older Mali & Adreno devices and Android 13+ flagships.
 */
enum class ShaderTier {
    /** Android 13+ (API 33+) on non-low-RAM hardware with capable GPU: full AGSL RuntimeShaders. */
    FULL_AGSL,
    /** Pre-Android 13, low-RAM (`isLowRamDevice` or <= 3.5 GB RAM), or legacy GPU: hardware Brush gradients. */
    LIGHTWEIGHT_GRADIENT
}

@Immutable
data class DeviceCapabilities(
    val isLowRam: Boolean,
    val isWeakGpu: Boolean,
    val shaderTier: ShaderTier,
    val canUseRenderEffectBlur: Boolean,
    val maxCanvasWidth: Int,
    val maxCanvasHeight: Int,
    val recommendedHeroArtworkPx: Int,
    val recommendedListArtworkPx: Int
) {
    val canUseAgsl: Boolean get() = shaderTier == ShaderTier.FULL_AGSL
    val targetShaderFrameIntervalNs: Long
        get() = if (shaderTier == ShaderTier.FULL_AGSL && !isLowRam && !isWeakGpu) 16_000_000L else 33_000_000L

    fun withLightweightEffects(): DeviceCapabilities = copy(
        isWeakGpu = true,
        shaderTier = ShaderTier.LIGHTWEIGHT_GRADIENT,
        canUseRenderEffectBlur = false
    )
}

object DevicePerformanceTier {
    private const val LOW_RAM_BYTES_THRESHOLD = 3_500_000_000L // <= ~3.5 GB total RAM (2-3 GB devices)

    @Volatile
    private var cachedCapabilities: DeviceCapabilities? = null

    fun capabilities(context: Context): DeviceCapabilities {
        cachedCapabilities?.let { return it }
        val appContext = context.applicationContext
        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val systemLowRam = am?.isLowRamDevice == true
        val memInfo = ActivityManager.MemoryInfo()
        val totalMem = runCatching {
            am?.getMemoryInfo(memInfo)
            memInfo.totalMem
        }.getOrDefault(0L)
        val ramConstrained = systemLowRam || (totalMem in 1L..LOW_RAM_BYTES_THRESHOLD)
        val weakGpu = isLegacyGpu()
        val constrained = ramConstrained || weakGpu

        val tier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !constrained) {
            ShaderTier.FULL_AGSL
        } else {
            ShaderTier.LIGHTWEIGHT_GRADIENT
        }
        val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !constrained
        val maxCanvas = if (ramConstrained) 720 to 1280 else 1080 to 1920
        val heroPx = if (ramConstrained) 720 else 1080
        val listPx = 300

        return DeviceCapabilities(
            isLowRam = ramConstrained,
            isWeakGpu = weakGpu,
            shaderTier = tier,
            canUseRenderEffectBlur = canBlur,
            maxCanvasWidth = maxCanvas.first,
            maxCanvasHeight = maxCanvas.second,
            recommendedHeroArtworkPx = heroPx,
            recommendedListArtworkPx = listPx
        ).also { cachedCapabilities = it }
    }

    fun isLowRamDevice(context: Context): Boolean = capabilities(context).isLowRam

    fun canUseAgslShaders(context: Context): Boolean = capabilities(context).canUseAgsl

    fun canUseRenderEffectBlur(context: Context): Boolean = capabilities(context).canUseRenderEffectBlur

    private fun isLegacyGpu(): Boolean {
        val renderer = runCatching { GLES10.glGetString(GLES10.GL_RENDERER) }.getOrNull().orEmpty()
        if (renderer.isBlank()) return false
        val lower = renderer.lowercase()
        return lower.contains("mali-4") ||
            lower.contains("mali-t") ||
            lower.contains("mali-g3") ||
            lower.contains("mali-g51") ||
            lower.contains("mali-g52") ||
            lower.contains("mali-g57") ||
            lower.contains("adreno (tm) 3") ||
            lower.contains("adreno (tm) 4") ||
            lower.contains("adreno (tm) 5") ||
            lower.contains("adreno (tm) 610") ||
            lower.contains("adreno (tm) 612") ||
            lower.contains("powervr ge8") ||
            lower.contains("swiftshader")
    }
}

/** True when the Now Playing sheet (or another full-screen modal) occludes the underlying screens and mini player. */
val LocalSheetOccluded = compositionLocalOf { false }

@Composable
fun rememberDeviceCapabilities(): DeviceCapabilities {
    val context = LocalContext.current
    val lightweight = LocalLightweightEffects.current
    val base = remember(context.applicationContext) {
        DevicePerformanceTier.capabilities(context)
    }
    return remember(base, lightweight) {
        if (!lightweight) base else base.withLightweightEffects()
    }
}
