package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal data class FlyingHeartSeed(
    val startXFraction: Float,
    val startYFraction: Float,
    val horizontalDriftFraction: Float,
    val swayAmplitudeDp: Float,
    val swayCycles: Float,
    val riseFraction: Float,
    val baseSizeDp: Float,
    val startDelayFraction: Float,
    val rotationAmplitudeDeg: Float,
    val colorMix: Float
)

internal data class FlyingHeartState(
    val xPx: Float,
    val yPx: Float,
    val scale: Float,
    val alpha: Float,
    val rotationDeg: Float,
    val sizePx: Float
)

internal object HeartBurstDefaults {
    val MiniSeeds: List<FlyingHeartSeed> = listOf(
        FlyingHeartSeed(0.50f, 0.50f, -0.55f, 5f, 1.2f, 0.95f, 9f, 0.00f, -18f, 0.0f),
        FlyingHeartSeed(0.50f, 0.50f, 0.58f, 5f, 1.4f, 0.92f, 8.5f, 0.04f, 20f, 0.35f),
        FlyingHeartSeed(0.50f, 0.50f, -0.22f, 6f, 1.5f, 1.15f, 10f, 0.06f, -12f, 0.65f),
        FlyingHeartSeed(0.50f, 0.50f, 0.24f, 6f, 1.3f, 1.12f, 9.5f, 0.08f, 14f, 0.20f),
        FlyingHeartSeed(0.50f, 0.50f, -0.82f, 4f, 1.1f, 0.72f, 7.5f, 0.10f, -24f, 0.85f),
        FlyingHeartSeed(0.50f, 0.50f, 0.80f, 4f, 1.1f, 0.70f, 7.5f, 0.12f, 24f, 0.50f),
        FlyingHeartSeed(0.50f, 0.50f, 0.02f, 5f, 1.8f, 1.24f, 8f, 0.14f, -8f, 0.10f)
    )

    val HeroSeeds: List<FlyingHeartSeed> = listOf(
        FlyingHeartSeed(0.50f, 0.52f, -0.18f, 18f, 1.6f, 0.38f, 22f, 0.00f, -16f, 0.05f),
        FlyingHeartSeed(0.50f, 0.52f, 0.20f, 16f, 1.5f, 0.36f, 20f, 0.02f, 18f, 0.30f),
        FlyingHeartSeed(0.46f, 0.55f, -0.28f, 22f, 1.8f, 0.42f, 17f, 0.04f, -22f, 0.55f),
        FlyingHeartSeed(0.54f, 0.55f, 0.27f, 20f, 1.7f, 0.41f, 18f, 0.05f, 21f, 0.80f),
        FlyingHeartSeed(0.42f, 0.58f, -0.12f, 24f, 2.0f, 0.46f, 15f, 0.07f, -14f, 0.15f),
        FlyingHeartSeed(0.58f, 0.58f, 0.14f, 22f, 1.9f, 0.45f, 15f, 0.08f, 15f, 0.45f),
        FlyingHeartSeed(0.50f, 0.50f, 0.00f, 14f, 2.1f, 0.48f, 24f, 0.03f, 8f, 0.70f),
        FlyingHeartSeed(0.36f, 0.62f, -0.16f, 18f, 1.6f, 0.40f, 13f, 0.10f, -26f, 0.90f),
        FlyingHeartSeed(0.64f, 0.62f, 0.16f, 18f, 1.6f, 0.39f, 14f, 0.11f, 26f, 0.25f),
        FlyingHeartSeed(0.48f, 0.60f, -0.07f, 16f, 2.2f, 0.44f, 16f, 0.13f, -10f, 0.60f),
        FlyingHeartSeed(0.52f, 0.60f, 0.08f, 15f, 2.0f, 0.43f, 16f, 0.14f, 11f, 0.38f),
        FlyingHeartSeed(0.30f, 0.66f, -0.06f, 16f, 1.4f, 0.35f, 12f, 0.16f, -19f, 0.75f),
        FlyingHeartSeed(0.70f, 0.66f, 0.06f, 16f, 1.4f, 0.35f, 12f, 0.17f, 19f, 0.12f)
    )
}

internal fun computeFlyingHeartParticleState(
    globalProgress: Float,
    seed: FlyingHeartSeed,
    containerWidthPx: Float,
    containerHeightPx: Float,
    densityScale: Float,
    riseDistancePx: Float = containerHeightPx * seed.riseFraction,
    spreadWidthPx: Float = containerWidthPx
): FlyingHeartState? {
    val span = (1f - seed.startDelayFraction).coerceAtLeast(0.05f)
    val local = ((globalProgress - seed.startDelayFraction) / span).coerceIn(0f, 1f)
    if (local <= 0f || local >= 1f) return null

    // Ease-out upward launch
    val easeOut = 1f - (1f - local) * (1f - local) * (1f - local)
    val sway = sin(local * seed.swayCycles * 2.0 * PI).toFloat() * seed.swayAmplitudeDp * densityScale
    val xPx = seed.startXFraction * containerWidthPx +
        seed.horizontalDriftFraction * spreadWidthPx * easeOut +
        sway
    val yPx = seed.startYFraction * containerHeightPx - riseDistancePx * easeOut

    val popIn = (local / 0.18f).coerceIn(0f, 1f)
    val shrinkOut = (1f - ((local - 0.55f) / 0.45f).coerceIn(0f, 1f) * 0.35f)
    val scale = (0.35f + 0.75f * popIn) * shrinkOut

    val alphaIn = (local / 0.12f).coerceIn(0f, 1f)
    val alphaOut = if (local < 0.58f) 1f else (1f - (local - 0.58f) / 0.42f).coerceIn(0f, 1f)
    val alpha = (alphaIn * alphaOut).coerceIn(0f, 1f)

    val rotationDeg = sin(local * PI * 1.5).toFloat() * seed.rotationAmplitudeDeg
    val sizePx = seed.baseSizeDp * densityScale * scale

    return FlyingHeartState(
        xPx = xPx,
        yPx = yPx,
        scale = scale,
        alpha = alpha,
        rotationDeg = rotationDeg,
        sizePx = sizePx
    )
}

internal fun computeHeroCenterHeartState(progress: Float): Pair<Float, Float> {
    val t = progress.coerceIn(0f, 1f)
    if (t <= 0f || t >= 0.78f) return 0f to 0f
    val local = (t / 0.78f).coerceIn(0f, 1f)
    val scale = when {
        local < 0.22f -> {
            val u = local / 0.22f
            0.35f + (1.26f - 0.35f) * FastOutSlowInEasing.transform(u)
        }
        local < 0.42f -> {
            val u = (local - 0.22f) / 0.20f
            1.26f + (0.98f - 1.26f) * FastOutSlowInEasing.transform(u)
        }
        else -> {
            val u = (local - 0.42f) / 0.58f
            0.98f + 0.14f * u
        }
    }
    val alphaIn = (local / 0.14f).coerceIn(0f, 1f)
    val alphaOut = if (local < 0.55f) 1f else (1f - (local - 0.55f) / 0.45f).coerceIn(0f, 1f)
    return scale to (alphaIn * alphaOut).coerceIn(0f, 1f)
}

private fun buildHeartPath(path: Path, cx: Float, cy: Float, halfSize: Float) {
    // Plump, balanced Material 3 style heart with full rounded lobes and a soft bottom tip.
    path.reset()
    val w = halfSize
    val h = halfSize
    path.moveTo(cx, cy + h * 0.88f)
    path.cubicTo(
        cx - w * 1.18f, cy + h * 0.22f,
        cx - w * 1.24f, cy - h * 0.68f,
        cx - w * 0.56f, cy - h * 0.84f
    )
    path.cubicTo(
        cx - w * 0.24f, cy - h * 0.92f,
        cx - w * 0.04f, cy - h * 0.72f,
        cx, cy - h * 0.50f
    )
    path.cubicTo(
        cx + w * 0.04f, cy - h * 0.72f,
        cx + w * 0.24f, cy - h * 0.92f,
        cx + w * 0.56f, cy - h * 0.84f
    )
    path.cubicTo(
        cx + w * 1.24f, cy - h * 0.68f,
        cx + w * 1.18f, cy + h * 0.22f,
        cx, cy + h * 0.88f
    )
    path.close()
}

private fun burstHeartColor(baseTint: Color, mix: Float): Color {
    val rose = Color(0xFFFF3B6B)
    val coral = Color(0xFFFF6B8B)
    val bright = Color(0xFFFF9DB8)
    val paletteColor = when {
        mix < 0.4f -> lerp(rose, baseTint, mix / 0.4f)
        mix < 0.75f -> lerp(baseTint, coral, (mix - 0.4f) / 0.35f)
        else -> lerp(coral, bright, (mix - 0.75f) / 0.25f)
    }
    return paletteColor
}

/**
 * Animated Like Heart IconButton: performs an elastic heart pop-up and emits flying mini hearts
 * whenever the user taps to like a track ([isLiked] false -> true). Never fires spuriously when
 * recycled inside a list or switching between already-liked tracks because [burstKey] resets count.
 */
@Composable
fun LikeHeartButton(
    isLiked: Boolean,
    likedTint: Color,
    unlikedTint: Color,
    contentDescription: String,
    burstKey: Any,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp
) {
    var localBurstCount by remember(burstKey) { mutableIntStateOf(0) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val iconScale = remember(burstKey) { Animatable(1f) }
    val burstProgress = remember(burstKey) { Animatable(0f) }
    val reusablePath = remember { Path() }

    LaunchedEffect(localBurstCount) {
        if (localBurstCount <= 0) return@LaunchedEffect
        iconScale.snapTo(0.75f)
        iconScale.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessMedium
            )
        )
    }

    LaunchedEffect(localBurstCount) {
        if (localBurstCount <= 0) return@LaunchedEffect
        burstProgress.snapTo(0f)
        burstProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 600, easing = LinearEasing)
        )
        burstProgress.snapTo(0f)
    }

    Box(
        modifier = modifier.graphicsLayer { clip = false },
        contentAlignment = Alignment.Center
    ) {
        if (burstProgress.value > 0f) {
            // matchParentSize: draws past button bounds without resizing layout.
            // Clean M3 burst: soft tonal ring + 8 symmetric radial spark dots.
            Canvas(modifier = Modifier.matchParentSize()) {
                val p = burstProgress.value
                val eased = FastOutSlowInEasing.transform(p)
                val center = Offset(size.width / 2f, size.height / 2f)
                val maxR = (iconSize * 1.12f).toPx()

                // Expanding crisp ring
                val ringAlpha = (1f - p).coerceIn(0f, 1f) * 0.55f
                val ringRadius = (iconSize * 0.35f).toPx() + (maxR - (iconSize * 0.35f).toPx()) * eased
                drawCircle(
                    color = likedTint.copy(alpha = ringAlpha),
                    radius = ringRadius,
                    center = center,
                    style = Stroke(width = 2.dp.toPx() * (1f - p * 0.7f))
                )

                // 8 symmetric radial M3 dot sparks
                val dotAlpha = if (p < 0.25f) p / 0.25f else (1f - (p - 0.25f) / 0.75f).coerceIn(0f, 1f)
                val dotBaseR = (iconSize * 0.52f).toPx()
                val dotDist = dotBaseR + (maxR * 0.62f) * eased
                val dotSize = 2.6.dp.toPx() * (1f - p * 0.55f)
                for (i in 0 until 8) {
                    val angle = (i * (PI / 4.0) - PI / 2.0).toFloat()
                    val dist = if (i % 2 == 0) dotDist else dotDist * 0.84f
                    val color = burstHeartColor(likedTint, i / 8f).copy(alpha = dotAlpha * 0.9f)
                    drawCircle(
                        color = color,
                        radius = if (i % 2 == 0) dotSize else dotSize * 0.78f,
                        center = Offset(center.x + cos(angle) * dist, center.y + sin(angle) * dist)
                    )
                }
            }
        }

        IconButton(
            onClick = {
                if (!isLiked) {
                    localBurstCount++
                    haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                }
                onClick()
            }
        ) {
            Icon(
                imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = contentDescription,
                tint = if (isLiked) likedTint else unlikedTint,
                modifier = Modifier
                    .size(iconSize)
                    .graphicsLayer {
                        val s = iconScale.value
                        scaleX = s
                        scaleY = s
                    }
            )
        }
    }
}

/**
 * Material 3 Expressive full-screen like celebration overlay:
 * - Bouncy spring overshoot (`dampingRatio = 0.38f`) on a rotating 9-lobed M3 Expressive scallop badge
 * - Glowing center heart pop with expanding expressive pulse ring & 4-point M3 sparkles
 * - Floating mini hearts rising through the stage.
 */
@Composable
fun HeroLikeHeartsOverlay(
    burstTrigger: Int,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    if (burstTrigger <= 0) return
    val progress = remember { Animatable(0f) }
    val heroSpringScale = remember { Animatable(0f) }
    val heartPath = remember { Path() }
    val scallopPath = remember { Path() }
    val sparklePath = remember { Path() }

    LaunchedEffect(burstTrigger) {
        heroSpringScale.snapTo(0.28f)
        heroSpringScale.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.38f, stiffness = 360f)
        )
    }

    LaunchedEffect(burstTrigger) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 880, easing = LinearEasing)
        )
        progress.snapTo(0f)
    }

    val p = progress.value
    if (p <= 0f || p >= 1f) return

    Canvas(modifier = modifier.fillMaxSize()) {
        val (baseScale, heroAlpha) = computeHeroCenterHeartState(p)
        val m3Scale = if (p < 0.72f) maxOf(baseScale, heroSpringScale.value) else baseScale
        if (heroAlpha > 0.01f) {
            val centerPt = Offset(size.width * 0.5f, size.height * 0.44f)
            val ringProgress = (p / 0.68f).coerceIn(0f, 1f)
            val ringEased = FastOutSlowInEasing.transform(ringProgress)

            // Soft 12-lobe M3 Expressive cookie backdrop
            val scallopRadius = 58.dp.toPx() * m3Scale
            buildExpressiveScallopPath(
                path = scallopPath,
                cx = centerPt.x,
                cy = centerPt.y,
                meanR = scallopRadius,
                lobes = 12f,
                depth = 0.06f * (1f - p * 0.4f),
                rotRad = p * 0.8f
            )
            drawPath(
                path = scallopPath,
                color = lerp(Color(0xFFFF3B6B), accentColor, 0.30f).copy(alpha = heroAlpha * 0.22f)
            )

            // Clean expanding M3 pulse ring
            drawCircle(
                color = lerp(Color(0xFFFF3B6B), accentColor, 0.25f).copy(alpha = (1f - ringProgress) * 0.52f),
                radius = 44.dp.toPx() + 56.dp.toPx() * ringEased,
                center = centerPt,
                style = Stroke(width = (3.dp.toPx() * (1f - ringProgress * 0.6f)).coerceAtLeast(0.8f))
            )

            // 8 symmetric 4-point M3 sparkles radiating cleanly outward
            val sparkProgress = (p / 0.72f).coerceIn(0f, 1f)
            val sparkAlpha = (1f - sparkProgress) * heroAlpha * 0.92f
            if (sparkAlpha > 0.02f) {
                val sparkEased = FastOutSlowInEasing.transform(sparkProgress)
                for (idx in 0 until 8) {
                    val ang = (idx * (PI / 4.0) - PI / 2.0).toFloat()
                    val dist = (if (idx % 2 == 0) 56.dp else 48.dp).toPx() + 42.dp.toPx() * sparkEased
                    val r = (if (idx % 2 == 0) 6.5.dp else 4.5.dp).toPx() * (1f - sparkProgress * 0.38f)
                    val sx = centerPt.x + dist * cos(ang)
                    val sy = centerPt.y + dist * sin(ang)
                    buildExpressiveSparklePath(sparklePath, sx, sy, r)
                    drawPath(sparklePath, color = burstHeartColor(accentColor, idx / 8f).copy(alpha = sparkAlpha))
                }
            }

            // Plump rounded M3 center heart
            val halfHero = 38.dp.toPx() * m3Scale
            buildHeartPath(heartPath, centerPt.x, centerPt.y, halfHero)
            drawPath(
                path = heartPath,
                color = lerp(Color(0xFFFF2D55), accentColor, 0.20f).copy(alpha = heroAlpha * 0.96f)
            )
        }
    }
}

/**
 * Material 3 Expressive breaking heart animation triggered when double-tapping an already-liked song:
 * bounces inside a scalloped M3 Expressive badge, flashes a fracture bolt down the middle as the
 * container ripples outward, and splits into left/right halves with small fractured shards falling away.
 */
@Composable
fun HeroBrokenHeartOverlay(
    burstTrigger: Int,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    if (burstTrigger <= 0) return
    val progress = remember { Animatable(0f) }
    val splitSpring = remember { Animatable(0f) }
    val heartPath = remember { Path() }
    val scallopPath = remember { Path() }
    val leftClip = remember { Path() }
    val rightClip = remember { Path() }
    val crackLine = remember { Path() }
    val shardPath = remember { Path() }

    LaunchedEffect(burstTrigger) {
        splitSpring.snapTo(0.32f)
        splitSpring.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.44f, stiffness = 400f)
        )
    }

    LaunchedEffect(burstTrigger) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 920, easing = LinearEasing)
        )
        progress.snapTo(0f)
    }

    val p = progress.value
    if (p <= 0f || p >= 1f) return

    Canvas(modifier = modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.44f
        val popT = (p / 0.24f).coerceIn(0f, 1f)
        val splitT = ((p - 0.16f) / 0.84f).coerceIn(0f, 1f)
        val splitEase = 1f - (1f - splitT) * (1f - splitT)
        val scale = if (p < 0.24f) maxOf(0.42f + 0.68f * FastOutSlowInEasing.transform(popT), splitSpring.value) else 1.08f - 0.14f * splitT
        val alpha = when {
            p < 0.12f -> p / 0.12f
            splitT > 0.55f -> (1f - (splitT - 0.55f) / 0.45f).coerceIn(0f, 1f)
            else -> 1f
        }
        if (alpha <= 0.01f) return@Canvas

        val badgeAlpha = (1f - splitEase * 0.9f).coerceIn(0f, 1f) * alpha * 0.30f
        if (badgeAlpha > 0.01f) {
            buildExpressiveScallopPath(
                path = scallopPath,
                cx = cx,
                cy = cy,
                meanR = 60.dp.toPx() * (scale + splitEase * 0.18f),
                lobes = 9f,
                depth = 0.11f * (1f - splitEase),
                rotRad = -p * 0.9f
            )
            drawPath(
                path = scallopPath,
                color = lerp(Color(0xFFFF3B6B), accentColor, 0.25f).copy(alpha = badgeAlpha)
            )
        }

        val halfHero = 40.dp.toPx() * scale
        buildHeartPath(heartPath, cx, cy, halfHero)

        val topY = cy - halfHero * 0.8f
        val botY = cy + halfHero * 1.3f
        val jag1X = cx + halfHero * 0.16f
        val jag1Y = cy - halfHero * 0.15f
        val jag2X = cx - halfHero * 0.16f
        val jag2Y = cy + halfHero * 0.25f
        val botCrackX = cx + halfHero * 0.04f

        leftClip.reset()
        leftClip.moveTo(cx - halfHero * 1.8f, topY)
        leftClip.lineTo(cx, topY)
        leftClip.lineTo(jag1X, jag1Y)
        leftClip.lineTo(jag2X, jag2Y)
        leftClip.lineTo(botCrackX, botY)
        leftClip.lineTo(cx - halfHero * 1.8f, botY)
        leftClip.close()

        rightClip.reset()
        rightClip.moveTo(cx, topY)
        rightClip.lineTo(cx + halfHero * 1.8f, topY)
        rightClip.lineTo(cx + halfHero * 1.8f, botY)
        rightClip.lineTo(botCrackX, botY)
        rightClip.lineTo(jag2X, jag2Y)
        rightClip.lineTo(jag1X, jag1Y)
        rightClip.close()

        val heartColor = lerp(Color(0xFFFF3B6B), accentColor, 0.20f).copy(alpha = alpha * 0.94f)
        val dx = 30.dp.toPx() * splitEase
        val dy = 46.dp.toPx() * splitT * splitT

        withTransform({
            translate(left = -dx, top = dy)
            rotate(degrees = -26f * splitEase, pivot = Offset(cx, cy))
        }) {
            clipPath(leftClip) {
                drawPath(path = heartPath, color = heartColor)
            }
        }

        withTransform({
            translate(left = dx, top = dy)
            rotate(degrees = 26f * splitEase, pivot = Offset(cx, cy))
        }) {
            clipPath(rightClip) {
                drawPath(path = heartPath, color = heartColor)
            }
        }

        if (splitT > 0.05f && splitT < 0.78f) {
            val shardAlpha = ((1f - (splitT / 0.78f)) * alpha * 0.85f).coerceIn(0f, 1f)
            val sdx = 14.dp.toPx() * splitEase
            val sdy = 34.dp.toPx() * splitT
            listOf(-1f, 1f).forEachIndexed { idx, sign ->
                val sx = cx + sign * (10.dp.toPx() + sdx)
                val sy = cy + 10.dp.toPx() + sdy * (1f + idx * 0.25f)
                buildExpressiveSparklePath(shardPath, sx, sy, 5.dp.toPx() * (1f - splitT * 0.5f))
                drawPath(shardPath, color = heartColor.copy(alpha = shardAlpha))
            }
        }

        if (splitT < 0.36f) {
            val crackAlpha = (1f - splitT / 0.36f) * alpha * 0.95f
            crackLine.reset()
            crackLine.moveTo(cx, cy - halfHero * 0.35f)
            crackLine.lineTo(jag1X, jag1Y)
            crackLine.lineTo(jag2X, jag2Y)
            crackLine.lineTo(botCrackX, cy + halfHero * 0.85f)
            drawPath(
                path = crackLine,
                color = Color.White.copy(alpha = crackAlpha),
                style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

private fun buildExpressiveScallopPath(
    path: Path,
    cx: Float,
    cy: Float,
    meanR: Float,
    lobes: Float = 9f,
    depth: Float = 0.12f,
    rotRad: Float = 0f
) {
    val steps = 120
    path.reset()
    for (i in 0 until steps) {
        val theta = (i.toFloat() / steps) * (2f * PI.toFloat())
        val r = meanR * (1f + depth * cos(lobes * theta))
        val angle = theta + rotRad
        val x = cx + r * cos(angle)
        val y = cy + r * sin(angle)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
}

private fun buildExpressiveSparklePath(path: Path, cx: Float, cy: Float, outerR: Float) {
    val innerR = outerR * 0.28f
    path.reset()
    path.moveTo(cx, cy - outerR)
    path.quadraticTo(cx + innerR * 0.5f, cy - innerR * 0.5f, cx + outerR, cy)
    path.quadraticTo(cx + innerR * 0.5f, cy + innerR * 0.5f, cx, cy + outerR)
    path.quadraticTo(cx - innerR * 0.5f, cy + innerR * 0.5f, cx - outerR, cy)
    path.quadraticTo(cx - innerR * 0.5f, cy - innerR * 0.5f, cx, cy - outerR)
    path.close()
}
