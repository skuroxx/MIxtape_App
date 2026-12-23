package com.example.ui.components

/**
 * The look of the soft, glowing layer behind the cover on the Now Playing screen.
 *
 * Apple publishes no blur or scale formula for Now Playing, so these are compositing targets chosen to reproduce its
 * look: the blurred copy is enlarged so its soft edges never show, blurred by a fixed share of the screen's shorter
 * side (so it looks the same on a phone and a tablet), lifted slightly in saturation, and darkened so text on top
 * stays readable.
 */
internal object AmbientBackdropSpec {
    /** The blurred copy is drawn this much larger than the screen (1.35 to 1.8 keeps the edges out of view). */
    const val SCALE = 1.5f

    /** Blur as a share of the screen's shorter side, as it appears on screen. */
    const val BLUR_FRACTION = 0.16f
    const val MIN_BLUR_DP = 60f
    const val MAX_BLUR_DP = 120f

    /** 1.0 = the cover's own colours; a little more makes the glow richer rather than grey. */
    const val SATURATION = 1.25f

    /** How strongly the blurred copy shows over the backdrop colours. */
    const val LAYER_ALPHA = 0.55f

    /** Black laid over the blurred copy (25 to 45 %) so labels and controls on top keep their contrast. */
    const val SCRIM_ALPHA = 0.30f

    /**
     * The radius to hand to `Modifier.blur`. The blur is applied to the layer before it is enlarged by [SCALE], so what
     * the eye sees is the radius times the scale; dividing by [SCALE] makes the on-screen blur the wanted share.
     */
    fun blurRadiusDp(shorterSideDp: Float): Float =
        (shorterSideDp * BLUR_FRACTION).coerceIn(MIN_BLUR_DP, MAX_BLUR_DP) / SCALE
}
