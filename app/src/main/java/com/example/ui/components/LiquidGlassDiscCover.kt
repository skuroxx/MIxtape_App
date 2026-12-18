package com.example.ui.components

import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassOptics
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.hazeSource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Authentic crystal-clear Liquid Glass modifier (matching PrismClearGlass / iOS 26 lens optics):
 *  - Zero milky fill in the center so content beneath stays crystal-clear.
 *  - Android 12+ (API 31+): real Haze 2.1.0 `hazeGlass` with high edge refraction & specular response.
 *  - Android 7–11 (API 24–30): crisp, pure-clear Fresnel rim & top-left/bottom-right specular
 *    refraction border with ultra-light tint so it never looks opaque or artificial.
 */
@Composable
fun Modifier.theaterLiquidGlass(
    hazeState: HazeState,
    shape: Shape,
    tintAlpha: Float = 0.03f,
    refractionStrength: Float = 0.65f,
    refractionHeightFraction: Float = 0.24f,
    refractionDisplacement: Dp = 20.dp,
    specularIntensity: Float = 0.80f,
    borderWidth: Dp = 0.9.dp
): Modifier {
    val style = remember(
        shape,
        tintAlpha,
        refractionStrength,
        refractionHeightFraction,
        refractionDisplacement,
        specularIntensity
    ) {
        GlassStyle.clear.then {
            shape(shape as? RoundedCornerShape ?: RoundedCornerShape(16.dp))
            backgroundColor(Color.Transparent)
            tint(Color.White.copy(alpha = tintAlpha))
            specularIntensity(specularIntensity)
            ambientResponse(0.42f)
            edgeSoftness(1.dp)
            edgeShadow(Color.Black.copy(alpha = 0.14f))
            optics(
                GlassOptics.clear.copy(
                    refractionStrength = refractionStrength,
                    refractionHeightFraction = refractionHeightFraction,
                    refractionDisplacement = refractionDisplacement,
                    blurRadius = OpticalSizeValue.Fixed(6.dp)
                )
            )
        }
    }

    if (com.example.ui.theme.LocalSolidMaterial.current) {
        return this
            .clip(shape)
            .background(Color(0xFF17181E))
            .border(
                width = borderWidth,
                color = Color.White.copy(alpha = 0.16f),
                shape = shape
            )
    }
    val caps = com.example.ui.theme.rememberDeviceCapabilities()
    return this
        .shadow(
            elevation = if (caps.isLowRam) 6.dp else 16.dp,
            shape = shape,
            ambientColor = Color.Black.copy(alpha = 0.36f),
            spotColor = Color.Black.copy(alpha = 0.46f)
        )
        .clip(shape)
        .then(
            if (caps.canUseRenderEffectBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier.hazeGlass(
                    input = HazeInput.Sources(state = hazeState),
                    style = style
                )
            } else {
                // Android 7–11: crystal-clear optical glass simulation (pure clear center, subtle edge refraction tint)
                Modifier.background(
                    Brush.radialGradient(
                        0.0f to Color.White.copy(alpha = 0.015f),
                        0.72f to Color.White.copy(alpha = 0.025f),
                        1.0f to Color.White.copy(alpha = 0.10f)
                    )
                )
            }
        )
        .border(
            width = borderWidth,
            brush = Brush.linearGradient(
                0.0f to Color.White.copy(alpha = 0.82f),
                0.22f to Color.White.copy(alpha = 0.22f),
                0.50f to Color.White.copy(alpha = 0.08f),
                0.78f to Color.White.copy(alpha = 0.26f),
                1.0f to Color.White.copy(alpha = 0.72f)
            ),
            shape = shape
        )
}

private const val MAX_TILT_DEG = 14f
private const val DEG2RAD = 0.017453292f

/** Depth of each layer inside the case, as a fraction of the case width (deeper = shifts more when tilted). */
private const val TRAY_DEPTH = 0.16f
private const val DISC_DEPTH = 0.08f

/**
 * Crystal-clear Liquid Glass CD jewel case with a rotating optical artwork disc inside, in true 3D.
 *
 * Look (matches the glowing clear-case reference): bright edge-lit double frame, stepped snap tabs on the
 * top & bottom, thumb-latch notch on the left, double rail on the right, a bloom of white light around the
 * whole case, and a tray ring + spindle hub for the disc.
 *
 * 3D architecture (no extra libraries, all `graphicsLayer`):
 *  1. The whole assembly is rotated with `rotationX/rotationY` + a camera distance, so you get real
 *     perspective foreshortening. It idles with a slow float/sway, leans toward your finger while you press
 *     (touch is observed in the Initial pass and never consumed, so tap-to-eject and the swipe-to-skip drag
 *     on the parent keep working) and turns a little as the disc slides out.
 *  2. Depth parallax: back tray, disc and front lid sit at different depths and shift against each other
 *     as the case tilts. Four edge connectors link the front frame to the back tray so the acrylic reads as
 *     a thick box rather than a flat sticker.
 *  3. A specular sweep on the lid slides across the glass in the direction of the tilt.
 *
 * Optical stack (unchanged):
 *  - Back crystal tray: Haze liquid-glass refracting the ambient backdrop.
 *  - Rotating & sliding disc, registered as a `hazeSource` (`discHazeState`). Tap to slide it out / in.
 *  - Front crystal lid: Haze liquid-glass sampling `discHazeState`, refracting the disc through the glass.
 *
 * @param tilt3d set false to disable all 3D motion (e.g. for a reduce-motion / battery-saver setting).
 */
@Composable
fun LiquidGlassDiscCover(
    artworkUrl: String,
    isPlaying: Boolean,
    discEjected: Boolean,
    backdropHazeState: HazeState,
    onToggleEject: () -> Unit,
    modifier: Modifier = Modifier,
    discOffsetFractionOverride: Float? = null,
    discAlphaOverride: Float = 1f,
    discExtraScale: Float = 1f,
    discExtraRotationDeg: Float = 0f,
    crossfadeArtwork: Boolean = true,
    tilt3d: Boolean = true
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val caseShape = RoundedCornerShape(10.dp)
    val isResumed = rememberIsResumed()
    val effectiveTilt = tilt3d && !com.example.ui.theme.LocalSolidMaterial.current

    // Local HazeState so the front crystal lid optically refracts the live spinning & sliding disc underneath!
    val discHazeState = remember { HazeState() }

    // Smooth angular velocity coasting (24 deg/s playing, coasts smoothly to 0 when paused)
    var angleDeg by remember { mutableFloatStateOf(0f) }
    var angularVelocity by remember { mutableFloatStateOf(if (isPlaying && effectiveTilt) 24f else 0f) }
    val playingState = rememberUpdatedState(isPlaying && effectiveTilt && isResumed)

    // Only run the per-frame coast loop while playing, resumed, or coasting to a stop (0 idle CPU when paused)
    LaunchedEffect(isPlaying, isResumed) {
        var lastNanos = 0L
        while (playingState.value || angularVelocity > 0.02f) {
            withFrameNanos { nanos ->
                val dt = if (lastNanos == 0L) 0.016f
                else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNanos = nanos

                val targetVel = if (playingState.value) 24f else 0f
                val blend = (dt * 4.2f).coerceIn(0f, 1f)
                angularVelocity += (targetVel - angularVelocity) * blend
                if (angularVelocity > 0.02f) {
                    angleDeg = (angleDeg + angularVelocity * dt) % 360f
                } else if (!playingState.value) {
                    angularVelocity = 0f
                }
            }
        }
    }

    // Spring-driven disc slide-out interaction (0f = seated inside case, 1f = slid out to the right).
    // Held as State<Float> and read ONLY inside graphicsLayer so slide animations never trigger recomposition.
    val slideProgressState = animateFloatAsState(
        targetValue = if (discEjected) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "disc_slide_out"
    )

    val discScaleState = animateFloatAsState(
        targetValue = when {
            discEjected -> 1.02f
            isPlaying -> 1.0f
            else -> 0.985f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "disc_scale"
    )

    // ---------------------------------------------------------------------------------------------
    // 3D tilt state. Everything below is only READ inside graphicsLayer / Canvas draw lambdas, so the
    // idle sway and touch lean never trigger recomposition.
    // ---------------------------------------------------------------------------------------------
    val swayAState: androidx.compose.runtime.State<Float>?
    val swayBState: androidx.compose.runtime.State<Float>?
    if (effectiveTilt && isResumed) {
        val sway = rememberInfiniteTransition(label = "case_sway")
        swayAState = sway.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing)),
            label = "sway_a"
        )
        swayBState = sway.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(6400, easing = LinearEasing)),
            label = "sway_b"
        )
    } else {
        swayAState = null
        swayBState = null
    }

    // Finger position relative to the case centre, -1..1 on each axis (0 when not touching)
    var pressX by remember { mutableFloatStateOf(0f) }
    var pressY by remember { mutableFloatStateOf(0f) }
    val pressSpring = spring<Float>(dampingRatio = 0.62f, stiffness = Spring.StiffnessLow)
    val smoothPressXState = animateFloatAsState(targetValue = pressX, animationSpec = pressSpring, label = "press_x")
    val smoothPressYState = animateFloatAsState(targetValue = pressY, animationSpec = pressSpring, label = "press_y")

    val effectiveOffsetFractionProvider = { discOffsetFractionOverride ?: (0.28f * slideProgressState.value) }
    val slideN = { (effectiveOffsetFractionProvider() / 0.28f).coerceIn(0f, 1.35f) }

    // Compose rotationY > 0 sends the RIGHT edge away from the viewer; rotationX > 0 sends the TOP edge away.
    // So pressing the right/top of the case sinks that side, like pushing on a real object.
    // If the lean ever looks inverted on a device, flip the sign of the smoothPress* terms here (one line).
    val rotYDeg = {
        if (!tilt3d) 0f
        else (sin(swayAState?.value ?: 0f) * 5f + smoothPressXState.value * 9f - slideN() * 7f).coerceIn(-MAX_TILT_DEG, MAX_TILT_DEG)
    }
    val rotXDeg = {
        if (!tilt3d) 0f
        else (1.5f + sin(swayBState?.value ?: 0f) * 3.5f - smoothPressYState.value * 9f).coerceIn(-MAX_TILT_DEG, MAX_TILT_DEG)
    }

    val discArtPx = minOf(com.example.ui.theme.LocalArtworkResolutionPx.current, 1024)
    val artworkRequest = remember(artworkUrl, discArtPx, crossfadeArtwork) {
        ImageRequest.Builder(context)
            .data(artworkUrl.ifBlank { null })
            .size(discArtPx)
            .allowRgb565(false)
            .apply {
                if (crossfadeArtwork) crossfade(350) else crossfade(false)
            }
            .build()
    }

    val cameraDistancePx = 14f * density.density

    // Container does NOT clip its children so the disc can slide cleanly out past the right edge of the case.
    BoxWithConstraints(
        modifier = modifier
            // Watch (never consume) touches so the case can lean toward the finger.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull()
                        if (change != null && change.pressed) {
                            val caseSidePx = minOf(size.height.toFloat(), size.width * 0.78f)
                            val half = (caseSidePx * 0.5f).coerceAtLeast(1f)
                            pressX = ((change.position.x - half) / half).coerceIn(-1f, 1f)
                            pressY = ((change.position.y - size.height * 0.5f) / half).coerceIn(-1f, 1f)
                        } else {
                            pressX = 0f
                            pressY = 0f
                        }
                    }
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggleEject
            ),
        contentAlignment = Alignment.CenterStart
    ) {
        // Reserve ~26% breathing room on the right inside this box so the disc can slide out without clipping
        val caseSize = minOf(maxHeight, maxWidth * 0.78f)
        val caseSizePx = with(density) { caseSize.toPx() }
        val spineFraction = 0.095f
        val discBaseOffsetX = caseSize * (spineFraction * 0.42f)
        val discSize = caseSize * 0.82f

        // In-plane shift of a layer sitting `depth` (fraction of case width) behind the front lid.
        // Deeper layers slide against the tilt, exactly like looking into a real glass box.
        val parallax: (Float) -> Offset = { depth ->
            val sy = sin(rotYDeg() * DEG2RAD)
            val sx = sin(rotXDeg() * DEG2RAD)
            Offset(-sy * depth * caseSizePx, sx * depth * caseSizePx)
        }
        val pivotX = if (constraints.maxWidth > 0) (caseSizePx * 0.5f) / constraints.maxWidth else 0.5f

        // 3D stage: rotates the whole case (tray + disc + lid + glow) about the CASE centre
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationY = rotYDeg()
                    rotationX = rotXDeg()
                    cameraDistance = cameraDistancePx
                    transformOrigin = TransformOrigin(pivotX, 0.5f)
                },
            contentAlignment = Alignment.CenterStart
        ) {
            // =====================================================================================
            // LAYER 0: edge-light bloom + 3D thickness connectors (behind everything, unclipped)
            // =====================================================================================
            Canvas(modifier = Modifier.size(caseSize)) {
                val w = size.width
                val h = size.height
                val r = 10.dp.toPx()
                val ring = (w * 0.011f).coerceAtLeast(1.5f)

                // Soft white bloom hugging the whole case (reference has a strong glow on every edge)
                for (i in 0..6) {
                    val t = 1f - i / 7f
                    val spread = i * w * 0.0105f
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.20f * t * t),
                        topLeft = Offset(-spread, -spread),
                        size = Size(w + spread * 2f, h + spread * 2f),
                        cornerRadius = CornerRadius(r + spread),
                        style = Stroke(width = ring * 1.6f)
                    )
                }

                // Thickness: four rails from the front frame corners back to the tray corners
                val off = parallax(TRAY_DEPTH)
                val inset = r * 0.35f
                val rail = (w * 0.0026f).coerceAtLeast(1f)
                val corners = listOf(
                    Offset(inset, inset),
                    Offset(w - inset, inset),
                    Offset(inset, h - inset),
                    Offset(w - inset, h - inset)
                )
                for (c in corners) {
                    drawLine(
                        brush = Brush.linearGradient(
                            colors = listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.10f)),
                            start = c,
                            end = c + off
                        ),
                        start = c,
                        end = c + off,
                        strokeWidth = rail
                    )
                }
            }

            // =====================================================================================
            // SOURCE SCENE FOR FRONT LID REFRACTION: Back crystal tray + Rotating Disc
            // =====================================================================================
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(discHazeState),
                contentAlignment = Alignment.CenterStart
            ) {
                // LAYER 1: Back crystal acrylic tray (deepest layer, refracts ambient backdrop)
                Box(
                    modifier = Modifier
                        .size(caseSize)
                        .graphicsLayer {
                            val o = parallax(TRAY_DEPTH)
                            translationX = o.x
                            translationY = o.y
                        }
                        .theaterLiquidGlass(
                            hazeState = backdropHazeState,
                            shape = caseShape,
                            tintAlpha = 0.025f,
                            refractionStrength = 0.84f,
                            refractionHeightFraction = 0.24f,
                            refractionDisplacement = 32.dp,
                            specularIntensity = 0.72f,
                            borderWidth = 0.8.dp
                        )
                ) {
                    // Circular tray seat (double ring like the reference) + spindle teeth
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val cx = w * 0.5f + w * (spineFraction * 0.42f)
                        val cy = h * 0.5f
                        val trayR = w * 0.432f

                        // Outer tray rim (wide faint band)
                        drawCircle(
                            color = Color.White.copy(alpha = 0.14f),
                            radius = trayR * 1.065f,
                            center = Offset(cx, cy),
                            style = Stroke(width = (w * 0.0030f).coerceAtLeast(1f))
                        )
                        // Crisp tray groove
                        drawCircle(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.46f),
                                    Color.White.copy(alpha = 0.07f),
                                    Color.White.copy(alpha = 0.40f)
                                ),
                                start = Offset(cx - trayR, cy - trayR),
                                end = Offset(cx + trayR, cy + trayR)
                            ),
                            radius = trayR,
                            center = Offset(cx, cy),
                            style = Stroke(width = (w * 0.0048f).coerceAtLeast(1.3f))
                        )

                        // Spindle ring + its four little retaining dimples (visible when the disc slides out)
                        val spindleR = w * 0.088f
                        drawCircle(
                            color = Color.White.copy(alpha = 0.30f),
                            radius = spindleR,
                            center = Offset(cx, cy),
                            style = Stroke(width = (w * 0.0045f).coerceAtLeast(1.2f))
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.16f),
                            radius = spindleR * 0.62f,
                            center = Offset(cx, cy),
                            style = Stroke(width = 1f)
                        )
                        for (k in 0 until 4) {
                            val a = (k * 90f + 45f) * DEG2RAD
                            drawCircle(
                                color = Color.White.copy(alpha = 0.34f),
                                radius = (w * 0.0065f).coerceAtLeast(1.2f),
                                center = Offset(cx + cos(a) * spindleR * 0.8f, cy + sin(a) * spindleR * 0.8f)
                            )
                        }
                    }
                }

                // LAYER 2: Rotating optical artwork disc (mid depth; slides out to the right on click / swap)
                Box(
                    modifier = Modifier
                        .size(caseSize)
                        .graphicsLayer {
                            val o = parallax(DISC_DEPTH)
                            translationX = caseSizePx * effectiveOffsetFractionProvider() + o.x
                            translationY = o.y
                            alpha = discAlphaOverride
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .offset(x = discBaseOffsetX)
                            .size(discSize)
                            .graphicsLayer {
                                val combinedScale = discScaleState.value * discExtraScale
                                scaleX = combinedScale
                                scaleY = combinedScale
                                shadowElevation = (8f + 14f * slideN()).dp.toPx()
                                shape = CircleShape
                                ambientShadowColor = Color.Black.copy(alpha = 0.45f)
                                spotShadowColor = Color.Black.copy(alpha = 0.58f)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        // Rotating artwork with punched center spindle hole
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    rotationZ = (angleDeg + discExtraRotationDeg) % 360f
                                    compositingStrategy = CompositingStrategy.Offscreen
                                }
                                .clip(CircleShape)
                                .drawWithContent {
                                    drawContent()
                                    drawCircle(
                                        color = Color.Black,
                                        radius = size.minDimension * 0.082f,
                                        center = center,
                                        blendMode = BlendMode.DstOut
                                    )
                                }
                        ) {
                            AsyncImage(
                                model = artworkRequest,
                                placeholder = painterResource(R.drawable.img_disc_placeholder),
                                error = painterResource(R.drawable.img_disc_placeholder),
                                fallback = painterResource(R.drawable.img_disc_placeholder),
                                contentDescription = "Rotating album disc",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        // Stationary optical disc specular light cones + crystal polycarbonate center hub
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val d = size.minDimension
                            val r = d * 0.5f

                            // Anisotropic opposing optical CD light sheen
                            drawCircle(
                                brush = Brush.sweepGradient(
                                    0.00f to Color.Transparent,
                                    0.08f to Color.White.copy(alpha = 0.16f),
                                    0.14f to Color.White.copy(alpha = 0.24f),
                                    0.20f to Color.Transparent,
                                    0.50f to Color.Transparent,
                                    0.58f to Color.White.copy(alpha = 0.14f),
                                    0.64f to Color.White.copy(alpha = 0.22f),
                                    0.70f to Color.Transparent,
                                    1.00f to Color.Transparent,
                                    center = center
                                ),
                                radius = r * 0.99f,
                                center = center
                            )

                            // Razor-sharp outer polycarbonate disc rim
                            drawCircle(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.68f),
                                        Color.White.copy(alpha = 0.10f),
                                        Color.White.copy(alpha = 0.58f)
                                    ),
                                    start = Offset(0f, 0f),
                                    end = Offset(d, d)
                                ),
                                radius = r - 0.8.dp.toPx(),
                                center = center,
                                style = Stroke(width = (d * 0.0055f).coerceAtLeast(1.3f))
                            )

                            // Ultra-fine concentric data-track shimmer rings
                            for (frac in floatArrayOf(0.92f, 0.78f, 0.64f, 0.48f)) {
                                drawCircle(
                                    color = Color.White.copy(alpha = 0.06f),
                                    radius = r * frac,
                                    center = center,
                                    style = Stroke(width = 0.7f)
                                )
                            }

                            // Multi-layered crystal polycarbonate center clamping hub
                            val outerHubR = r * 0.365f
                            val mirrorBandR = r * 0.295f
                            val clampR = r * 0.225f
                            val holeR = r * 0.164f

                            drawCircle(
                                brush = Brush.radialGradient(
                                    0.00f to Color.Transparent,
                                    0.44f to Color.Transparent,
                                    0.46f to Color.White.copy(alpha = 0.30f),
                                    0.62f to Color.White.copy(alpha = 0.10f),
                                    0.78f to Color.White.copy(alpha = 0.24f),
                                    0.94f to Color.White.copy(alpha = 0.32f),
                                    1.00f to Color.Transparent,
                                    center = center,
                                    radius = outerHubR
                                ),
                                radius = outerHubR,
                                center = center
                            )
                            drawCircle(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.85f),
                                        Color.White.copy(alpha = 0.15f),
                                        Color.White.copy(alpha = 0.75f)
                                    ),
                                    start = Offset(center.x - outerHubR, center.y - outerHubR),
                                    end = Offset(center.x + outerHubR, center.y + outerHubR)
                                ),
                                radius = outerHubR,
                                center = center,
                                style = Stroke(width = (d * 0.007f).coerceAtLeast(1.5f))
                            )
                            drawCircle(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.58f),
                                        Color.White.copy(alpha = 0.10f),
                                        Color.White.copy(alpha = 0.54f)
                                    ),
                                    start = Offset(center.x + mirrorBandR, center.y - mirrorBandR),
                                    end = Offset(center.x - mirrorBandR, center.y + mirrorBandR)
                                ),
                                radius = mirrorBandR,
                                center = center,
                                style = Stroke(width = (d * 0.005f).coerceAtLeast(1.1f))
                            )
                            drawCircle(
                                color = Color.White.copy(alpha = 0.46f),
                                radius = clampR,
                                center = center,
                                style = Stroke(width = (d * 0.0045f).coerceAtLeast(1.0f))
                            )
                            drawCircle(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.90f),
                                        Color.White.copy(alpha = 0.24f),
                                        Color.White.copy(alpha = 0.82f)
                                    ),
                                    start = Offset(center.x - holeR, center.y - holeR),
                                    end = Offset(center.x + holeR, center.y + holeR)
                                ),
                                radius = holeR,
                                center = center,
                                style = Stroke(width = (d * 0.0065f).coerceAtLeast(1.4f))
                            )
                        }
                    }
                }
            }

            // =====================================================================================
            // LAYER 3: FRONT CRYSTAL LIQUID-GLASS LID (closest to the viewer, OVER the disc)
            // =====================================================================================
            Box(
                modifier = Modifier
                    .size(caseSize)
                    .theaterLiquidGlass(
                        hazeState = discHazeState,
                        shape = caseShape,
                        tintAlpha = 0.018f,
                        refractionStrength = 0.90f,
                        refractionHeightFraction = 0.22f,
                        refractionDisplacement = 34.dp,
                        specularIntensity = 0.88f,
                        borderWidth = 1.0.dp
                    )
            ) {
                // Edge-lit architectural details drawn like the reference: glowing rim, stepped inner
                // frame, snap tabs, thumb latch, right-hand rail. Zero milky fill.
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val corner = 10.dp.toPx()
                    val fine = (w * 0.0032f).coerceAtLeast(1.0f)
                    val crisp = (w * 0.0052f).coerceAtLeast(1.5f)
                    val spineX = w * spineFraction
                    val tiltXn = (rotYDeg() / MAX_TILT_DEG).coerceIn(-1f, 1f)
                    val tiltYn = (rotXDeg() / MAX_TILT_DEG).coerceIn(-1f, 1f)

                    // --- Moving specular sweep: slides across the glass with the tilt --------------------
                    val sweepCx = w * (0.5f + tiltXn * 0.6f)
                    val sweepCy = h * (0.5f - tiltYn * 0.3f)
                    drawRect(
                        brush = Brush.linearGradient(
                            0.0f to Color.Transparent,
                            0.5f to Color.White.copy(alpha = 0.15f),
                            1.0f to Color.Transparent,
                            start = Offset(sweepCx - w * 0.30f, sweepCy - h * 0.5f),
                            end = Offset(sweepCx + w * 0.30f, sweepCy + h * 0.5f)
                        )
                    )

                    // --- Outer rim (bright) + stepped inner frames --------------------------------------
                    val rimInset = crisp * 0.8f
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            0.0f to Color.White.copy(alpha = 1.0f),
                            0.35f to Color.White.copy(alpha = 0.62f),
                            0.65f to Color.White.copy(alpha = 0.70f),
                            1.0f to Color.White.copy(alpha = 1.0f),
                            start = Offset.Zero,
                            end = Offset(w, h)
                        ),
                        topLeft = Offset(rimInset, rimInset),
                        size = Size(w - rimInset * 2f, h - rimInset * 2f),
                        cornerRadius = CornerRadius(corner),
                        style = Stroke(width = crisp * 1.5f)
                    )
                    val step1 = w * 0.030f
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.55f),
                        topLeft = Offset(step1, step1),
                        size = Size(w - step1 * 2f, h - step1 * 2f),
                        cornerRadius = CornerRadius(corner * 0.7f),
                        style = Stroke(width = fine)
                    )
                    val step2 = w * 0.052f
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.24f),
                        topLeft = Offset(step2, step2),
                        size = Size(w - step2 * 2f, h - step2 * 2f),
                        cornerRadius = CornerRadius(corner * 0.5f),
                        style = Stroke(width = fine * 0.8f)
                    )

                    // --- Bright corner catch-lights ------------------------------------------------------
                    val cr = corner * 2f
                    val arcW = crisp * 1.9f
                    val arcBrush = SolidColor(Color.White.copy(alpha = 0.95f))
                    drawArc(arcBrush, 180f, 90f, false, Offset(rimInset, rimInset), Size(cr, cr), style = Stroke(arcW))
                    drawArc(arcBrush, 270f, 90f, false, Offset(w - cr - rimInset, rimInset), Size(cr, cr), style = Stroke(arcW))
                    drawArc(arcBrush, 0f, 90f, false, Offset(w - cr - rimInset, h - cr - rimInset), Size(cr, cr), style = Stroke(arcW))
                    drawArc(arcBrush, 90f, 90f, false, Offset(rimInset, h - cr - rimInset), Size(cr, cr), style = Stroke(arcW))

                    // --- Left spine channel (faint) ------------------------------------------------------
                    drawLine(
                        brush = Brush.verticalGradient(
                            0.0f to Color.White.copy(alpha = 0.60f),
                            0.50f to Color.White.copy(alpha = 0.14f),
                            1.0f to Color.White.copy(alpha = 0.60f)
                        ),
                        start = Offset(spineX, h * 0.03f),
                        end = Offset(spineX, h * 0.97f),
                        strokeWidth = fine
                    )

                    // --- Snap tabs: stepped notches along the top and bottom ----------------------------
                    val tabs = listOf(
                        0.115f to 0.060f,
                        0.270f to 0.105f,
                        0.575f to 0.085f,
                        0.775f to 0.105f
                    )
                    val tabH = h * 0.030f
                    for ((xf, wf) in tabs) {
                        val tx = w * xf
                        val tw = w * wf
                        for (ty in floatArrayOf(step1 + fine, h - step1 - fine - tabH)) {
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.30f)),
                                    startY = ty,
                                    endY = ty + tabH
                                ),
                                topLeft = Offset(tx, ty),
                                size = Size(tw, tabH),
                                cornerRadius = CornerRadius(tabH * 0.3f),
                                style = Stroke(width = fine)
                            )
                            // little inner step on each tab
                            drawLine(
                                color = Color.White.copy(alpha = 0.40f),
                                start = Offset(tx + tw * 0.2f, ty + tabH * 0.5f),
                                end = Offset(tx + tw * 0.8f, ty + tabH * 0.5f),
                                strokeWidth = fine * 0.8f
                            )
                        }
                    }

                    // --- Right-hand double rail ----------------------------------------------------------
                    for ((rx, a) in listOf(0.936f to 0.80f, 0.962f to 0.42f)) {
                        drawLine(
                            brush = Brush.verticalGradient(
                                0.0f to Color.White.copy(alpha = a),
                                0.5f to Color.White.copy(alpha = a * 0.45f),
                                1.0f to Color.White.copy(alpha = a)
                            ),
                            start = Offset(w * rx, h * 0.10f),
                            end = Offset(w * rx, h * 0.90f),
                            strokeWidth = if (a > 0.6f) crisp else fine
                        )
                    }
                    for (ry in floatArrayOf(0.10f, 0.90f)) {
                        drawLine(
                            color = Color.White.copy(alpha = 0.60f),
                            start = Offset(w * 0.936f, h * ry),
                            end = Offset(w * 0.962f, h * ry),
                            strokeWidth = fine
                        )
                    }

                    // --- Left thumb-latch recess ---------------------------------------------------------
                    val notchTop = h * 0.375f
                    val notchH = h * 0.235f
                    val notchW = w * 0.088f
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.98f),
                                Color.White.copy(alpha = 0.34f),
                                Color.White.copy(alpha = 0.92f)
                            ),
                            startY = notchTop,
                            endY = notchTop + notchH
                        ),
                        topLeft = Offset(w * 0.004f, notchTop),
                        size = Size(notchW, notchH),
                        cornerRadius = CornerRadius(5.dp.toPx()),
                        style = Stroke(width = crisp * 1.2f)
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.42f),
                        topLeft = Offset(w * 0.004f + notchW * 0.22f, notchTop + notchH * 0.14f),
                        size = Size(notchW * 0.56f, notchH * 0.72f),
                        cornerRadius = CornerRadius(3.dp.toPx()),
                        style = Stroke(width = fine)
                    )

                    // --- Top / bottom Fresnel catch-lines -----------------------------------------------
                    drawLine(
                        brush = Brush.horizontalGradient(
                            0.0f to Color.Transparent,
                            0.15f to Color.White.copy(alpha = 0.95f),
                            0.45f to Color.White.copy(alpha = 0.28f),
                            0.82f to Color.White.copy(alpha = 0.72f),
                            1.0f to Color.Transparent
                        ),
                        start = Offset(w * 0.03f, crisp * 0.55f),
                        end = Offset(w * 0.97f, crisp * 0.55f),
                        strokeWidth = crisp
                    )
                    drawLine(
                        brush = Brush.horizontalGradient(
                            0.0f to Color.Transparent,
                            0.20f to Color.White.copy(alpha = 0.52f),
                            0.55f to Color.White.copy(alpha = 0.18f),
                            0.88f to Color.White.copy(alpha = 0.86f),
                            1.0f to Color.Transparent
                        ),
                        start = Offset(w * 0.03f, h - crisp * 0.55f),
                        end = Offset(w * 0.97f, h - crisp * 0.55f),
                        strokeWidth = fine * 1.25f
                    )
                }
            }
        }
    }
}
