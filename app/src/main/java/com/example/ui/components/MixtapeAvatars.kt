package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class MixtapeAvatarCategory(val label: String) {
    ALL("All"),
    BOTS("Bots"),
    FANTASY("Fantasy"),
    COSMIC("Cosmic & Music"),
    EAST_ASIA("JP / CN"),
    HOLIDAY("Holiday")
}

data class MixtapeBorderSpec(
    val id: String,
    val name: String,
    val isAnimated: Boolean,
    val colors: List<Color>
)

object MixtapeBorders {
    val all: List<MixtapeBorderSpec> = listOf(
        MixtapeBorderSpec("none", "None", false, emptyList()),
        // Animated
        MixtapeBorderSpec("candy", "Candy Spin", true, listOf(Color(0xFFEF4444), Color(0xFFF8FAFC), Color(0xFFEF4444), Color(0xFFF8FAFC))),
        MixtapeBorderSpec("aurora", "Aurora Glow", true, listOf(Color(0xFF10B981), Color(0xFF38BDF8), Color(0xFFA855F7), Color(0xFFEF4444), Color(0xFFFACC15), Color(0xFF10B981))),
        MixtapeBorderSpec("snowring", "Snow Drift", true, listOf(Color(0xFFE0F2FE), Color(0xFF0C4A6E), Color(0xFFBAE6FD), Color(0xFF0C4A6E), Color(0xFFFFFFFF), Color(0xFF0C4A6E))),
        MixtapeBorderSpec("lights", "Fairy Lights", true, listOf(Color(0xFFFACC15), Color(0xFFEF4444), Color(0xFF22C55E), Color(0xFF38BDF8), Color(0xFFFACC15))),
        // Static
        MixtapeBorderSpec("gold", "Gold Wreath", false, listOf(Color(0xFFFEF08A), Color(0xFFCA8A04), Color(0xFFFDE047), Color(0xFFA16207))),
        MixtapeBorderSpec("ice", "Frosted Ice", false, listOf(Color(0xFFE0F2FE), Color(0xFF38BDF8), Color(0xFFBAE6FD), Color(0xFF0284C7))),
        MixtapeBorderSpec("ribbon", "Crimson Trim", false, listOf(Color(0xFFDC2626), Color(0xFFFACC15), Color(0xFF991B1B))),
        MixtapeBorderSpec("pine", "Midnight Pine", false, listOf(Color(0xFF065F46), Color(0xFF34D399), Color(0xFF064E3B)))
    )

    fun byId(id: String?): MixtapeBorderSpec? = all.firstOrNull { it.id == id }
}

/**
 * Draws an animated or static M3 profile border ring around any avatar content.
 */
@Composable
fun MixtapeBorderFrame(
    borderId: String?,
    shape: androidx.compose.ui.graphics.Shape,
    borderWidth: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val spec = MixtapeBorders.byId(borderId)
    if (spec == null || spec.id == "none" || spec.colors.isEmpty()) {
        androidx.compose.foundation.layout.Box(
            modifier = modifier.clip(shape),
            contentAlignment = androidx.compose.ui.Alignment.Center
        ) { content() }
        return
    }
    val rotation = if (spec.isAnimated) {
        val transition = rememberInfiniteTransition(label = "border_${spec.id}")
        val deg by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 4800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "border_rot"
        )
        deg
    } else 0f

    androidx.compose.foundation.layout.Box(
        modifier = modifier.clip(shape),
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Draw a circle larger than the diagonal so rotating sweep gradients never leave gaps in square corners.
            val coverRadius = kotlin.math.hypot(size.width, size.height) * 0.55f
            rotate(rotation) {
                val brush = if (spec.isAnimated) {
                    Brush.sweepGradient(spec.colors)
                } else {
                    Brush.linearGradient(spec.colors)
                }
                drawCircle(brush = brush, radius = coverRadius, center = center)
            }
        }
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(borderWidth)
                .clip(shape),
            contentAlignment = androidx.compose.ui.Alignment.Center
        ) {
            content()
        }
    }
}

data class MixtapeAvatarSpec(
    val id: String,
    val name: String,
    val category: MixtapeAvatarCategory,
    val animLabel: String,
    val description: String,
    val isAnimated: Boolean = true
)

object MixtapeAvatars {
    val all: List<MixtapeAvatarSpec> = listOf(
        // Bots (Animated)
        MixtapeAvatarSpec("beatbot", "BeatBot", MixtapeAvatarCategory.BOTS, "EQ Eyes", "Retro cube bot with live bouncing equalizer eyes."),
        MixtapeAvatarSpec("synthdroid", "SynthDroid", MixtapeAvatarCategory.BOTS, "Visor Scan", "Sleek cyber droid with a sweeping neon visor light."),
        MixtapeAvatarSpec("cassettepal", "CassettePal", MixtapeAvatarCategory.BOTS, "Spin Reels", "Classic mixtape buddy with spinning dual reels."),
        MixtapeAvatarSpec("bassunit", "BassUnit", MixtapeAvatarCategory.BOTS, "Bass Pulse", "Speaker bot vibrating to every sub-bass hit."),
        // Fantasy (Animated)
        MixtapeAvatarSpec("arcanemage", "ArcaneMage", MixtapeAvatarCategory.FANTASY, "Star Float", "Hooded spellcaster with glowing eyes and floating orb."),
        MixtapeAvatarSpec("starknight", "StarKnight", MixtapeAvatarCategory.FANTASY, "Visor Glow", "Celestial guardian with a radiant crest helm."),
        MixtapeAvatarSpec("kitsune", "Kitsune", MixtapeAvatarCategory.FANTASY, "Ear Wiggle", "Mystic spirit fox with playful ear twitch animation."),
        MixtapeAvatarSpec("moonsprite", "MoonSprite", MixtapeAvatarCategory.FANTASY, "Orbit Moon", "Dreamy lunar spirit drifting under orbiting stars."),
        // Cosmic & Music (Animated)
        MixtapeAvatarSpec("astrocat", "AstroCat", MixtapeAvatarCategory.COSMIC, "Zero-G Bob", "Spacefaring tabby drifting effortlessly in zero gravity."),
        MixtapeAvatarSpec("vinylghost", "VinylGhost", MixtapeAvatarCategory.COSMIC, "Spin Groove", "Playful audiophile spirit spinning inside a vinyl record."),
        MixtapeAvatarSpec("jellygroove", "JellyGroove", MixtapeAvatarCategory.COSMIC, "Squish Bounce", "Bouncy M3 expressive jelly grooving to the tempo."),
        MixtapeAvatarSpec("solarhalo", "SolarHalo", MixtapeAvatarCategory.COSMIC, "Sun Rotate", "Warm golden sun crest radiating steady kinetic energy."),
        // Japanese & Chinese (Static)
        MixtapeAvatarSpec("torii", "Torii Gate", MixtapeAvatarCategory.EAST_ASIA, "Static \u2022 JP", "Vermilion shrine gate silhouetted against a dusk sun.", isAnimated = false),
        MixtapeAvatarSpec("sakura", "Sakura", MixtapeAvatarCategory.EAST_ASIA, "Static \u2022 JP", "Soft cherry blossom emblem over a twilight sky.", isAnimated = false),
        MixtapeAvatarSpec("maneki", "Maneki", MixtapeAvatarCategory.EAST_ASIA, "Static \u2022 JP", "Minimal lucky neko silhouette with golden bell.", isAnimated = false),
        MixtapeAvatarSpec("lantern", "Lantern", MixtapeAvatarCategory.EAST_ASIA, "Static \u2022 CN", "Warm red and gold festival lantern with tassel.", isAnimated = false),
        MixtapeAvatarSpec("jadeseal", "JadeSeal", MixtapeAvatarCategory.EAST_ASIA, "Static \u2022 CN", "Emerald jade disc framed with a minimalist gold seal.", isAnimated = false),
        MixtapeAvatarSpec("bamboo", "Bamboo", MixtapeAvatarCategory.EAST_ASIA, "Static \u2022 CN", "Calm misty ink-wash bamboo stalks under a full moon.", isAnimated = false),
        // Christmas / Holiday
        MixtapeAvatarSpec("snowbot", "SnowBot", MixtapeAvatarCategory.HOLIDAY, "Snowfall", "Holiday bot in a Santa hat with gentle falling snow."),
        MixtapeAvatarSpec("santaneko", "SantaNeko", MixtapeAvatarCategory.HOLIDAY, "Ear Wiggle", "Festive cat wearing a Santa hat with ear wiggle."),
        MixtapeAvatarSpec("frostsprite", "FrostSprite", MixtapeAvatarCategory.HOLIDAY, "Crystal Spin", "Spinning snowflake crystal with glowing eyes."),
        MixtapeAvatarSpec("cocoapal", "CocoaPal", MixtapeAvatarCategory.HOLIDAY, "Steam Float", "Cozy hot cocoa mug with rising steam and marshmallows."),
        MixtapeAvatarSpec("jingleorb", "JingleOrb", MixtapeAvatarCategory.HOLIDAY, "Ornament Sway", "Shimmering holiday ornament with golden trim."),
        MixtapeAvatarSpec("pinewreath", "PineWreath", MixtapeAvatarCategory.HOLIDAY, "Static \u2022 Holiday", "Classic evergreen wreath with red holly berries.", isAnimated = false),
        MixtapeAvatarSpec("candycane", "CandyCane", MixtapeAvatarCategory.HOLIDAY, "Static \u2022 Holiday", "Striped peppermint cane tied with a festive bow.", isAnimated = false),
        MixtapeAvatarSpec("startree", "StarTree", MixtapeAvatarCategory.HOLIDAY, "Static \u2022 Holiday", "Geometric pine tree topped with a bright golden star.", isAnimated = false)
    )

    fun byId(id: String?): MixtapeAvatarSpec? = all.firstOrNull { it.id == id }
}

/**
 * Renders one of the custom Material 3 Expressive Mixtape avatars (12 animated + 6 static JP/CN) using native Compose Canvas.
 */
@Composable
fun MixtapeAvatarView(
    avatarId: String,
    modifier: Modifier = Modifier,
    animated: Boolean = true
) {
    val spec = MixtapeAvatars.byId(avatarId)
    val shouldAnimate = animated && (spec?.isAnimated != false)
    val phase = if (shouldAnimate) {
        val transition = rememberInfiniteTransition(label = "avatar_$avatarId")
        val p by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "avatar_phase"
        )
        p
    } else {
        0.15f
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val s = size.minDimension / 100f
        val rad = phase * (2f * PI.toFloat())
        val bob = sin(rad) * 2.6f * s
        val pulse = 1f + sin(rad * 2f) * 0.08f
        val spinDeg = phase * 360f
        val blink = if (phase in 0.90f..0.96f) 0.16f else 1f

        when (avatarId) {
            "beatbot" -> drawBeatBot(s, bob, pulse, rad)
            "synthdroid" -> drawSynthDroid(s, bob, sin(rad))
            "cassettepal" -> drawCassettePal(s, bob, spinDeg)
            "bassunit" -> drawBassUnit(s, pulse)
            "arcanemage" -> drawArcaneMage(s, bob, pulse, blink, sin(rad * 2f))
            "starknight" -> drawStarKnight(s, bob, pulse)
            "kitsune" -> drawKitsune(s, bob, blink, sin(rad * 2f))
            "moonsprite" -> drawMoonSprite(s, bob, spinDeg, blink)
            "astrocat" -> drawAstroCat(s, bob, blink, sin(rad * 2f))
            "vinylghost" -> drawVinylGhost(s, bob, spinDeg, blink)
            "jellygroove" -> drawJellyGroove(s, sin(rad * 2f), blink)
            "solarhalo" -> drawSolarHalo(s, spinDeg, pulse, blink)
            "torii" -> drawTorii(s)
            "sakura" -> drawSakura(s)
            "maneki" -> drawManeki(s)
            "lantern" -> drawLantern(s)
            "jadeseal" -> drawJadeSeal(s)
            "bamboo" -> drawBamboo(s)
            "snowbot" -> drawSnowBot(s, phase, pulse, blink)
            "santaneko" -> drawSantaNeko(s, blink, sin(rad * 2f))
            "frostsprite" -> drawFrostSprite(s, spinDeg, pulse, blink)
            "cocoapal" -> drawCocoaPal(s, bob, phase, blink)
            "jingleorb" -> drawJingleOrb(s, bob, sin(rad * 2f))
            "pinewreath" -> drawPineWreath(s)
            "candycane" -> drawCandyCane(s)
            "startree" -> drawStarTree(s)
            else -> drawBeatBot(s, bob, pulse, rad)
        }
    }
}

private fun DrawScope.bgGrad(c1: Color, c2: Color) {
    drawRect(Brush.linearGradient(listOf(c1, c2), Offset.Zero, Offset(size.width, size.height)))
}

private fun DrawScope.drawBeatBot(s: Float, bob: Float, pulse: Float, rad: Float) {
    bgGrad(Color(0xFF312E81), Color(0xFF5E5CE6))
    translate(top = bob) {
        drawLine(Color(0xFFA5B4FC), Offset(50 * s, 16 * s), Offset(50 * s, 28 * s), strokeWidth = 4 * s, cap = StrokeCap.Round)
        drawCircle(Color(0xFFFDE047), radius = 5 * s * pulse, center = Offset(50 * s, 14 * s))
        drawRoundRect(Color(0xFFE0E7FF), Offset(22 * s, 28 * s), Size(56 * s, 48 * s), CornerRadius(16 * s))
        drawRoundRect(Color(0xFF1E1B4B), Offset(30 * s, 39 * s), Size(40 * s, 22 * s), CornerRadius(8 * s))
        val h1 = (6f + 6f * (0.5f + 0.5f * sin(rad * 4f))) * s
        val h2 = (6f + 6f * (0.5f + 0.5f * cos(rad * 4f))) * s
        val h3 = (6f + 6f * (0.5f + 0.5f * sin(rad * 4f + 1.2f))) * s
        val h4 = (6f + 6f * (0.5f + 0.5f * cos(rad * 4f + 1.2f))) * s
        drawRoundRect(Color(0xFF38BDF8), Offset(36 * s, 56 * s - h1), Size(5 * s, h1), CornerRadius(2.5f * s))
        drawRoundRect(Color(0xFFA78BFA), Offset(44 * s, 56 * s - h2), Size(5 * s, h2), CornerRadius(2.5f * s))
        drawRoundRect(Color(0xFF38BDF8), Offset(52 * s, 56 * s - h3), Size(5 * s, h3), CornerRadius(2.5f * s))
        drawRoundRect(Color(0xFFF472B6), Offset(60 * s, 56 * s - h4), Size(5 * s, h4), CornerRadius(2.5f * s))
        drawRoundRect(Color(0xFF818CF8), Offset(16 * s, 44 * s), Size(6 * s, 16 * s), CornerRadius(3 * s))
        drawRoundRect(Color(0xFF818CF8), Offset(78 * s, 44 * s), Size(6 * s, 16 * s), CornerRadius(3 * s))
    }
}

private fun DrawScope.drawSynthDroid(s: Float, bob: Float, wave: Float) {
    bgGrad(Color(0xFF0F172A), Color(0xFF0E7490))
    translate(top = bob) {
        drawRoundRect(Color(0xFFCBD5E1), Offset(24 * s, 22 * s), Size(52 * s, 58 * s), CornerRadius(24 * s))
        drawRoundRect(Color(0xFF0F172A), Offset(28 * s, 42 * s), Size(44 * s, 16 * s), CornerRadius(8 * s))
        val scanX = (40f + wave * 9f) * s
        drawRoundRect(Color(0xFF22D3EE), Offset(scanX, 46 * s), Size(20 * s, 8 * s), CornerRadius(4 * s))
        val smile = Path().apply {
            moveTo(40 * s, 68 * s)
            quadraticTo(50 * s, 74 * s, 60 * s, 68 * s)
        }
        drawPath(smile, Color(0xFF0E7490), style = Stroke(3.5f * s, cap = StrokeCap.Round))
    }
}

private fun DrawScope.drawCassettePal(s: Float, bob: Float, spinDeg: Float) {
    bgGrad(Color(0xFF7C2D12), Color(0xFFEA580C))
    translate(top = bob) {
        drawRoundRect(Color(0xFFFEF3C7), Offset(16 * s, 28 * s), Size(68 * s, 44 * s), CornerRadius(10 * s))
        drawRoundRect(Color(0xFF292524), Offset(23 * s, 35 * s), Size(54 * s, 24 * s), CornerRadius(6 * s))
        rotate(spinDeg, Offset(37 * s, 47 * s)) {
            drawCircle(Color(0xFFFDE68A), 7 * s, Offset(37 * s, 47 * s))
            drawCircle(Color(0xFF292524), 2.5f * s, Offset(37 * s, 47 * s))
            drawRect(Color(0xFF292524), Offset(35.8f * s, 40 * s), Size(2.4f * s, 5 * s))
        }
        rotate(-spinDeg, Offset(63 * s, 47 * s)) {
            drawCircle(Color(0xFFFDE68A), 7 * s, Offset(63 * s, 47 * s))
            drawCircle(Color(0xFF292524), 2.5f * s, Offset(63 * s, 47 * s))
            drawRect(Color(0xFF292524), Offset(61.8f * s, 40 * s), Size(2.4f * s, 5 * s))
        }
        drawRoundRect(Color(0xFFEA580C), Offset(34 * s, 64 * s), Size(32 * s, 5 * s), CornerRadius(2.5f * s))
    }
}

private fun DrawScope.drawBassUnit(s: Float, pulse: Float) {
    bgGrad(Color(0xFF18181B), Color(0xFF3F3F46))
    val c = Offset(50 * s, 50 * s)
    drawCircle(Color(0xFF27272A), 32 * s * pulse, c)
    drawCircle(Color(0xFFA3E635), 32 * s * pulse, c, style = Stroke(3 * s))
    drawCircle(Color(0xFF18181B), 22 * s, c)
    drawCircle(Color(0xFF4D7C0F), 22 * s, c, style = Stroke(2 * s))
    drawCircle(Color(0xFFA3E635), 11 * s * pulse, c)
    drawCircle(Color(0xFFECFCCB).copy(alpha = 0.8f), 3 * s, Offset(46 * s, 46 * s))
}

private fun DrawScope.drawArcaneMage(s: Float, bob: Float, pulse: Float, blink: Float, twinkle: Float) {
    bgGrad(Color(0xFF2E1065), Color(0xFF7E22CE))
    drawCircle(Color(0xFFFDE047).copy(alpha = 0.4f + 0.6f * (0.5f + 0.5f * twinkle)), 3 * s, Offset(24 * s, 28 * s))
    drawCircle(Color(0xFFE879F9).copy(alpha = 0.4f + 0.6f * (0.5f - 0.5f * twinkle)), 3.5f * s, Offset(78 * s, 24 * s))
    translate(top = bob) {
        val hood = Path().apply {
            moveTo(50 * s, 16 * s)
            lineTo(80 * s, 76 * s)
            lineTo(20 * s, 76 * s)
            close()
        }
        drawPath(hood, Color(0xFF4C1D95))
        drawPath(hood, Color(0xFFC084FC), style = Stroke(2 * s, join = StrokeJoin.Round))
        drawOval(Color(0xFF0F0529), Offset(32 * s, 41 * s), Size(36 * s, 30 * s))
        scale(1f, blink, Offset(43 * s, 55 * s)) { drawCircle(Color(0xFFFDE047), 4 * s, Offset(43 * s, 55 * s)) }
        scale(1f, blink, Offset(57 * s, 55 * s)) { drawCircle(Color(0xFFFDE047), 4 * s, Offset(57 * s, 55 * s)) }
        drawCircle(Color(0xFF38BDF8), 7 * s * pulse, Offset(72 * s, 68 * s))
    }
}

private fun DrawScope.drawStarKnight(s: Float, bob: Float, pulse: Float) {
    bgGrad(Color(0xFF1E3A8A), Color(0xFF2563EB))
    translate(top = bob) {
        val crest = Path().apply {
            moveTo(50 * s, 12 * s)
            lineTo(58 * s, 28 * s)
            lineTo(42 * s, 28 * s)
            close()
        }
        drawPath(crest, Color(0xFFFACC15))
        drawRoundRect(Color(0xFFE2E8F0), Offset(26 * s, 25 * s), Size(48 * s, 56 * s), CornerRadius(20 * s))
        drawRoundRect(Color(0xFF0F172A), Offset(31 * s, 45 * s), Size(38 * s, 10 * s), CornerRadius(5 * s))
        drawRoundRect(Color(0xFF60A5FA).copy(alpha = 0.7f + 0.3f * (pulse - 0.92f).coerceAtLeast(0f) * 6f), Offset(36 * s, 48 * s), Size(28 * s, 4 * s), CornerRadius(2 * s))
        drawRoundRect(Color(0xFF94A3B8), Offset(47 * s, 55 * s), Size(6 * s, 22 * s), CornerRadius(3 * s))
    }
}

private fun DrawScope.drawKitsune(s: Float, bob: Float, blink: Float, earWave: Float) {
    bgGrad(Color(0xFF831843), Color(0xFFE11D48))
    translate(top = bob) {
        rotate(earWave * 5f, Offset(36 * s, 38 * s)) {
            drawPath(Path().apply { moveTo(24 * s, 42 * s); lineTo(32 * s, 14 * s); lineTo(46 * s, 34 * s); close() }, Color(0xFFFFF1F2))
            drawPath(Path().apply { moveTo(30 * s, 38 * s); lineTo(34 * s, 22 * s); lineTo(42 * s, 33 * s); close() }, Color(0xFFFB7185))
        }
        drawPath(Path().apply { moveTo(76 * s, 42 * s); lineTo(68 * s, 14 * s); lineTo(54 * s, 34 * s); close() }, Color(0xFFFFF1F2))
        drawPath(Path().apply { moveTo(70 * s, 38 * s); lineTo(66 * s, 22 * s); lineTo(58 * s, 33 * s); close() }, Color(0xFFFB7185))
        drawRoundRect(Color(0xFFFFF1F2), Offset(22 * s, 30 * s), Size(56 * s, 48 * s), CornerRadius(24 * s))
        scale(1f, blink, Offset(38 * s, 52 * s)) { drawCircle(Color(0xFF1E1B4B), 4.5f * s, Offset(38 * s, 52 * s)) }
        scale(1f, blink, Offset(62 * s, 52 * s)) { drawCircle(Color(0xFF1E1B4B), 4.5f * s, Offset(62 * s, 52 * s)) }
        drawPath(Path().apply { moveTo(46 * s, 60 * s); lineTo(54 * s, 60 * s); lineTo(50 * s, 65 * s); close() }, Color(0xFFE11D48))
    }
}

private fun DrawScope.drawMoonSprite(s: Float, bob: Float, spinDeg: Float, blink: Float) {
    bgGrad(Color(0xFF0C4A6E), Color(0xFF38BDF8))
    rotate(spinDeg, Offset(50 * s, 50 * s)) {
        drawCircle(Color(0xFFFDE047), 4 * s, Offset(20 * s, 50 * s))
        drawCircle(Color(0xFFE0F2FE), 3 * s, Offset(80 * s, 50 * s))
    }
    translate(top = bob) {
        drawCircle(Color(0xFFFEF9C3), 24 * s, Offset(50 * s, 50 * s))
        drawCircle(Color(0xFF1B7EB5), 18 * s, Offset(59 * s, 47 * s))
        scale(1f, blink, Offset(42 * s, 49 * s)) { drawCircle(Color(0xFF0C4A6E), 3 * s, Offset(42 * s, 49 * s)) }
        val smile = Path().apply { moveTo(38 * s, 58 * s); quadraticTo(44 * s, 62 * s, 50 * s, 58 * s) }
        drawPath(smile, Color(0xFF0C4A6E), style = Stroke(2.5f * s, cap = StrokeCap.Round))
    }
}

private fun DrawScope.drawAstroCat(s: Float, bob: Float, blink: Float, twinkle: Float) {
    bgGrad(Color(0xFF09090B), Color(0xFF312E81))
    drawCircle(Color.White.copy(alpha = 0.4f + 0.6f * (0.5f + 0.5f * twinkle)), 2 * s, Offset(18 * s, 22 * s))
    drawCircle(Color(0xFFFDE047).copy(alpha = 0.4f + 0.6f * (0.5f - 0.5f * twinkle)), 2.5f * s, Offset(82 * s, 30 * s))
    drawCircle(Color(0xFF38BDF8).copy(alpha = 0.4f + 0.6f * (0.5f + 0.5f * twinkle)), 2 * s, Offset(78 * s, 76 * s))
    translate(top = bob) {
        drawCircle(Color(0xFFE2E8F0).copy(alpha = 0.22f), 28 * s, Offset(50 * s, 52 * s))
        drawCircle(Color(0xFFF8FAFC), 28 * s, Offset(50 * s, 52 * s), style = Stroke(3 * s))
        drawPath(Path().apply { moveTo(34 * s, 46 * s); lineTo(36 * s, 30 * s); lineTo(46 * s, 40 * s); close() }, Color(0xFFFDBA74))
        drawPath(Path().apply { moveTo(66 * s, 46 * s); lineTo(64 * s, 30 * s); lineTo(54 * s, 40 * s); close() }, Color(0xFFFDBA74))
        drawCircle(Color(0xFFFDBA74), 18 * s, Offset(50 * s, 54 * s))
        scale(1f, blink, Offset(43 * s, 52 * s)) { drawCircle(Color(0xFF18181B), 3 * s, Offset(43 * s, 52 * s)) }
        scale(1f, blink, Offset(57 * s, 52 * s)) { drawCircle(Color(0xFF18181B), 3 * s, Offset(57 * s, 52 * s)) }
        drawCircle(Color(0xFFFB7185), 2.2f * s, Offset(50 * s, 58 * s))
    }
}

private fun DrawScope.drawVinylGhost(s: Float, bob: Float, spinDeg: Float, blink: Float) {
    bgGrad(Color(0xFF064E3B), Color(0xFF10B981))
    val c = Offset(50 * s, 50 * s)
    rotate(spinDeg, c) {
        drawCircle(Color(0xFF111827), 36 * s, c)
        drawCircle(Color(0xFF374151), 28 * s, c, style = Stroke(1.5f * s))
        drawCircle(Color(0xFF374151), 21 * s, c, style = Stroke(1.5f * s))
        drawArc(Color(0xFF6EE7B7).copy(alpha = 0.55f), -90f, 65f, false, Offset(14 * s, 14 * s), Size(72 * s, 72 * s), style = Stroke(2 * s, cap = StrokeCap.Round))
    }
    translate(top = bob) {
        drawCircle(Color(0xFFF8FAFC), 14 * s, c)
        scale(1f, blink, Offset(45 * s, 48 * s)) { drawCircle(Color(0xFF111827), 2.5f * s, Offset(45 * s, 48 * s)) }
        scale(1f, blink, Offset(55 * s, 48 * s)) { drawCircle(Color(0xFF111827), 2.5f * s, Offset(55 * s, 48 * s)) }
        drawOval(Color(0xFF111827), Offset(47 * s, 53 * s), Size(6 * s, 4 * s))
    }
}

private fun DrawScope.drawJellyGroove(s: Float, wave: Float, blink: Float) {
    bgGrad(Color(0xFF4A044E), Color(0xFFC026D3))
    val sx = 1f + wave * 0.06f
    val sy = 1f - wave * 0.07f
    scale(sx, sy, Offset(50 * s, 78 * s)) {
        drawRoundRect(Color(0xFF67E8F9), Offset(22 * s, 28 * s), Size(56 * s, 50 * s), CornerRadius(26 * s))
        drawOval(Color(0xFFECFEFF).copy(alpha = 0.6f), Offset(33 * s, 35 * s), Size(14 * s, 8 * s))
        scale(1f, blink, Offset(41 * s, 56 * s)) { drawCircle(Color(0xFF164E63), 4 * s, Offset(41 * s, 56 * s)) }
        scale(1f, blink, Offset(59 * s, 56 * s)) { drawCircle(Color(0xFF164E63), 4 * s, Offset(59 * s, 56 * s)) }
        val smile = Path().apply { moveTo(45 * s, 64 * s); quadraticTo(50 * s, 69 * s, 55 * s, 64 * s) }
        drawPath(smile, Color(0xFF164E63), style = Stroke(3 * s, cap = StrokeCap.Round))
    }
}

private fun DrawScope.drawSolarHalo(s: Float, spinDeg: Float, pulse: Float, blink: Float) {
    bgGrad(Color(0xFF713F12), Color(0xFFF59E0B))
    val c = Offset(50 * s, 50 * s)
    rotate(spinDeg, c) {
        repeat(8) { i ->
            rotate(i * 45f, c) {
                drawRoundRect(Color(0xFFFEF08A), Offset(46 * s, 12 * s), Size(8 * s, 14 * s), CornerRadius(4 * s))
            }
        }
    }
    drawCircle(Color(0xFFFEF9C3), 21 * s * pulse, c)
    scale(1f, blink, Offset(43 * s, 48 * s)) { drawCircle(Color(0xFF78350F), 3 * s, Offset(43 * s, 48 * s)) }
    scale(1f, blink, Offset(57 * s, 48 * s)) { drawCircle(Color(0xFF78350F), 3 * s, Offset(57 * s, 48 * s)) }
    val smile = Path().apply { moveTo(43 * s, 56 * s); quadraticTo(50 * s, 61 * s, 57 * s, 56 * s) }
    drawPath(smile, Color(0xFF78350F), style = Stroke(2.5f * s, cap = StrokeCap.Round))
}

// ---- Static Japanese & Chinese themed avatars ----

private fun DrawScope.drawTorii(s: Float) {
    bgGrad(Color(0xFF1F1229), Color(0xFF9F1239))
    drawCircle(Color(0xFFFDE68A), 24 * s, Offset(50 * s, 46 * s))
    // Distant Mount Fuji silhouette
    drawPath(
        Path().apply { moveTo(0f, 82 * s); lineTo(50 * s, 50 * s); lineTo(100 * s, 82 * s); lineTo(100 * s, 100 * s); lineTo(0f, 100 * s); close() },
        Color(0xFF27173A)
    )
    drawPath(
        Path().apply { moveTo(38 * s, 58 * s); lineTo(50 * s, 50 * s); lineTo(62 * s, 58 * s); lineTo(56 * s, 56 * s); lineTo(50 * s, 59 * s); lineTo(44 * s, 56 * s); close() },
        Color(0xFFF8FAFC)
    )
    // Vermilion Torii Gate
    val red = Color(0xFFEF4444)
    drawRoundRect(red, Offset(18 * s, 30 * s), Size(64 * s, 6 * s), CornerRadius(3 * s))
    drawRoundRect(Color(0xFF111827), Offset(16 * s, 27 * s), Size(68 * s, 4 * s), CornerRadius(2 * s))
    drawRoundRect(red, Offset(24 * s, 42 * s), Size(52 * s, 5 * s), CornerRadius(2.5f * s))
    drawRect(red, Offset(30 * s, 34 * s), Size(6 * s, 50 * s))
    drawRect(red, Offset(64 * s, 34 * s), Size(6 * s, 50 * s))
    drawRect(Color(0xFF111827), Offset(47.5f * s, 35 * s), Size(5 * s, 9 * s))
    drawRect(Color(0xFF0F172A), Offset(0f, 82 * s), Size(100 * s, 18 * s))
}

private fun DrawScope.drawSakura(s: Float) {
    bgGrad(Color(0xFF311B47), Color(0xFFEC4899))
    val c = Offset(50 * s, 50 * s)
    repeat(5) { i ->
        rotate(i * 72f, c) {
            drawOval(Color(0xFFFCE7F3), Offset(40 * s, 16 * s), Size(20 * s, 30 * s))
            drawCircle(Color(0xFFFBCFE8), 4 * s, Offset(50 * s, 19 * s))
        }
    }
    drawCircle(Color(0xFFBE185D), 9 * s, c)
    repeat(5) { i ->
        val ang = (i * 72f - 90f) * (PI / 180.0)
        val ex = 50 * s + (cos(ang) * 14 * s).toFloat()
        val ey = 50 * s + (sin(ang) * 14 * s).toFloat()
        drawLine(Color(0xFFFDE047), c, Offset(ex, ey), strokeWidth = 1.6f * s, cap = StrokeCap.Round)
        drawCircle(Color(0xFFFDE047), 2 * s, Offset(ex, ey))
    }
    // Floating petals
    drawOval(Color(0xFFFCE7F3).copy(alpha = 0.85f), Offset(16 * s, 20 * s), Size(10 * s, 6 * s))
    drawOval(Color(0xFFFCE7F3).copy(alpha = 0.85f), Offset(76 * s, 72 * s), Size(11 * s, 6 * s))
}

private fun DrawScope.drawManeki(s: Float) {
    bgGrad(Color(0xFF7F1D1D), Color(0xFFDC2626))
    // Ears
    drawPath(Path().apply { moveTo(26 * s, 44 * s); lineTo(32 * s, 16 * s); lineTo(46 * s, 34 * s); close() }, Color(0xFFFFFBEB))
    drawPath(Path().apply { moveTo(74 * s, 44 * s); lineTo(68 * s, 16 * s); lineTo(54 * s, 34 * s); close() }, Color(0xFFFFFBEB))
    drawPath(Path().apply { moveTo(31 * s, 38 * s); lineTo(34 * s, 23 * s); lineTo(42 * s, 33 * s); close() }, Color(0xFFEF4444))
    drawPath(Path().apply { moveTo(69 * s, 38 * s); lineTo(66 * s, 23 * s); lineTo(58 * s, 33 * s); close() }, Color(0xFFEF4444))
    // Face
    drawRoundRect(Color(0xFFFFFBEB), Offset(22 * s, 30 * s), Size(56 * s, 50 * s), CornerRadius(24 * s))
    // Eyes
    drawArc(Color(0xFF1C1917), 180f, 180f, false, Offset(33 * s, 47 * s), Size(12 * s, 8 * s), style = Stroke(3 * s, cap = StrokeCap.Round))
    drawArc(Color(0xFF1C1917), 180f, 180f, false, Offset(55 * s, 47 * s), Size(12 * s, 8 * s), style = Stroke(3 * s, cap = StrokeCap.Round))
    // Collar + Golden Bell
    drawRoundRect(Color(0xFFDC2626), Offset(28 * s, 69 * s), Size(44 * s, 7 * s), CornerRadius(3.5f * s))
    drawCircle(Color(0xFFFACC15), 7 * s, Offset(50 * s, 73 * s))
    drawCircle(Color(0xFF78350F), 2 * s, Offset(50 * s, 73 * s))
    drawLine(Color(0xFF78350F), Offset(50 * s, 75 * s), Offset(50 * s, 79 * s), strokeWidth = 1.6f * s)
}

private fun DrawScope.drawLantern(s: Float) {
    bgGrad(Color(0xFF2B0A0D), Color(0xFF7F1D1D))
    // Cord
    drawLine(Color(0xFFFACC15), Offset(50 * s, 6 * s), Offset(50 * s, 20 * s), strokeWidth = 2.5f * s)
    // Glow
    drawCircle(Color(0xFFFDE047).copy(alpha = 0.28f), 36 * s, Offset(50 * s, 48 * s))
    // Lantern body
    drawOval(Color(0xFFDC2626), Offset(24 * s, 22 * s), Size(52 * s, 50 * s))
    drawOval(Color(0xFFF59E0B).copy(alpha = 0.45f), Offset(33 * s, 26 * s), Size(34 * s, 42 * s))
    // Ribs
    drawOval(Color(0xFF991B1B), Offset(34 * s, 22 * s), Size(32 * s, 50 * s), style = Stroke(1.8f * s))
    // Top & bottom gold caps
    drawRoundRect(Color(0xFFFACC15), Offset(36 * s, 18 * s), Size(28 * s, 6 * s), CornerRadius(2 * s))
    drawRoundRect(Color(0xFFFACC15), Offset(36 * s, 70 * s), Size(28 * s, 6 * s), CornerRadius(2 * s))
    // Tassel
    drawLine(Color(0xFFFACC15), Offset(50 * s, 76 * s), Offset(50 * s, 88 * s), strokeWidth = 3 * s, cap = StrokeCap.Round)
    drawLine(Color(0xFFF59E0B), Offset(46 * s, 82 * s), Offset(46 * s, 91 * s), strokeWidth = 2 * s, cap = StrokeCap.Round)
    drawLine(Color(0xFFF59E0B), Offset(54 * s, 82 * s), Offset(54 * s, 91 * s), strokeWidth = 2 * s, cap = StrokeCap.Round)
}

private fun DrawScope.drawJadeSeal(s: Float) {
    bgGrad(Color(0xFF062C22), Color(0xFF047857))
    val c = Offset(50 * s, 50 * s)
    drawCircle(Color(0xFF10B981), 34 * s, c)
    drawCircle(Color(0xFFFDE047), 34 * s, c, style = Stroke(3.5f * s))
    drawCircle(Color(0xFF064E3B), 10 * s, c)
    drawCircle(Color(0xFFFDE047), 10 * s, c, style = Stroke(2.5f * s))
    // Minimal gold lattice seal frame
    drawRoundRect(Color(0xFFFDE047), Offset(28 * s, 28 * s), Size(44 * s, 44 * s), CornerRadius(8 * s), style = Stroke(2.2f * s))
    drawCircle(Color(0xFFFDE047), 3 * s, Offset(50 * s, 22 * s))
    drawCircle(Color(0xFFFDE047), 3 * s, Offset(50 * s, 78 * s))
    drawCircle(Color(0xFFFDE047), 3 * s, Offset(22 * s, 50 * s))
    drawCircle(Color(0xFFFDE047), 3 * s, Offset(78 * s, 50 * s))
}

private fun DrawScope.drawBamboo(s: Float) {
    bgGrad(Color(0xFF0B1F1C), Color(0xFF1E3A34))
    // Misty moon
    drawCircle(Color(0xFFECFDF5).copy(alpha = 0.88f), 22 * s, Offset(66 * s, 32 * s))
    // Bamboo stalks
    val stalk = Color(0xFF34D399)
    val dark = Color(0xFF065F46)
    drawLine(stalk, Offset(30 * s, 100 * s), Offset(32 * s, 10 * s), strokeWidth = 7 * s)
    drawLine(dark, Offset(26 * s, 68 * s), Offset(35 * s, 68 * s), strokeWidth = 2.5f * s)
    drawLine(dark, Offset(27 * s, 42 * s), Offset(36 * s, 42 * s), strokeWidth = 2.5f * s)
    drawLine(Color(0xFF6EE7B7), Offset(48 * s, 100 * s), Offset(46 * s, 28 * s), strokeWidth = 5 * s)
    drawLine(dark, Offset(44 * s, 62 * s), Offset(50 * s, 62 * s), strokeWidth = 2 * s)
    // Bamboo leaves
    drawOval(Color(0xFF10B981), Offset(32 * s, 30 * s), Size(22 * s, 6 * s))
    drawOval(Color(0xFF6EE7B7), Offset(10 * s, 46 * s), Size(18 * s, 5.5f * s))
    drawOval(Color(0xFF34D399), Offset(48 * s, 54 * s), Size(22 * s, 5.5f * s))
    drawOval(Color(0xFF10B981), Offset(50 * s, 72 * s), Size(16 * s, 5 * s))
}

// ---- Christmas / Holiday avatars ----

private fun DrawScope.drawSnowBot(s: Float, phase: Float, pulse: Float, blink: Float) {
    bgGrad(Color(0xFF0F172A), Color(0xFF1E3A5F))
    val y1 = ((phase * 120f) % 100f) * s
    val y2 = (((phase + 0.5f) * 120f) % 100f) * s
    drawCircle(Color.White.copy(alpha = 0.8f), 2.2f * s, Offset(18 * s, y1))
    drawCircle(Color(0xFFE0F2FE).copy(alpha = 0.8f), 2.6f * s, Offset(82 * s, y2))
    drawRoundRect(Color(0xFFE2E8F0), Offset(24 * s, 34 * s), Size(52 * s, 44 * s), CornerRadius(14 * s))
    drawRoundRect(Color(0xFF0F172A), Offset(31 * s, 45 * s), Size(38 * s, 20 * s), CornerRadius(8 * s))
    scale(1f, blink, Offset(42 * s, 55 * s)) { drawCircle(Color(0xFF38BDF8), 4 * s, Offset(42 * s, 55 * s)) }
    scale(1f, blink, Offset(58 * s, 55 * s)) { drawCircle(Color(0xFF38BDF8), 4 * s, Offset(58 * s, 55 * s)) }
    drawPath(Path().apply { moveTo(22 * s, 36 * s); lineTo(52 * s, 10 * s); lineTo(78 * s, 36 * s); close() }, Color(0xFFDC2626))
    drawRoundRect(Color(0xFFF8FAFC), Offset(20 * s, 32 * s), Size(60 * s, 8 * s), CornerRadius(4 * s))
    drawCircle(Color(0xFFF8FAFC), 6 * s * pulse, Offset(52 * s, 11 * s))
}

private fun DrawScope.drawSantaNeko(s: Float, blink: Float, earWave: Float) {
    bgGrad(Color(0xFF7F1D1D), Color(0xFFB91C1C))
    rotate(earWave * 5f, Offset(36 * s, 40 * s)) {
        drawPath(Path().apply { moveTo(24 * s, 48 * s); lineTo(30 * s, 22 * s); lineTo(44 * s, 38 * s); close() }, Color(0xFFFFFBEB))
    }
    drawPath(Path().apply { moveTo(76 * s, 48 * s); lineTo(70 * s, 22 * s); lineTo(56 * s, 38 * s); close() }, Color(0xFFFFFBEB))
    drawCircle(Color(0xFFFFFBEB), 25 * s, Offset(50 * s, 56 * s))
    scale(1f, blink, Offset(41 * s, 54 * s)) { drawCircle(Color(0xFF1C1917), 3.6f * s, Offset(41 * s, 54 * s)) }
    scale(1f, blink, Offset(59 * s, 54 * s)) { drawCircle(Color(0xFF1C1917), 3.6f * s, Offset(59 * s, 54 * s)) }
    drawCircle(Color(0xFFEF4444), 3 * s, Offset(50 * s, 61 * s))
    drawPath(Path().apply { moveTo(28 * s, 38 * s); lineTo(52 * s, 14 * s); lineTo(74 * s, 38 * s); close() }, Color(0xFFDC2626))
    drawRoundRect(Color(0xFFF8FAFC), Offset(26 * s, 35 * s), Size(48 * s, 7 * s), CornerRadius(3.5f * s))
    drawCircle(Color(0xFFF8FAFC), 5 * s, Offset(52 * s, 14 * s))
}

private fun DrawScope.drawFrostSprite(s: Float, spinDeg: Float, pulse: Float, blink: Float) {
    bgGrad(Color(0xFF082F49), Color(0xFF0284C7))
    val c = Offset(50 * s, 50 * s)
    rotate(spinDeg, c) {
        drawLine(Color(0xFFE0F2FE), Offset(50 * s, 16 * s), Offset(50 * s, 84 * s), 4 * s, StrokeCap.Round)
        drawLine(Color(0xFFE0F2FE), Offset(16 * s, 50 * s), Offset(84 * s, 50 * s), 4 * s, StrokeCap.Round)
        drawLine(Color(0xFF7DD3FC), Offset(26 * s, 26 * s), Offset(74 * s, 74 * s), 3 * s, StrokeCap.Round)
        drawLine(Color(0xFF7DD3FC), Offset(74 * s, 26 * s), Offset(26 * s, 74 * s), 3 * s, StrokeCap.Round)
    }
    drawCircle(Color(0xFFF0F9FF), 14 * s * pulse, c)
    scale(1f, blink, Offset(45 * s, 49 * s)) { drawCircle(Color(0xFF0369A1), 2.5f * s, Offset(45 * s, 49 * s)) }
    scale(1f, blink, Offset(55 * s, 49 * s)) { drawCircle(Color(0xFF0369A1), 2.5f * s, Offset(55 * s, 49 * s)) }
}

private fun DrawScope.drawCocoaPal(s: Float, bob: Float, phase: Float, blink: Float) {
    bgGrad(Color(0xFF451A03), Color(0xFF92400E))
    val steamAlpha = (0.4f + 0.6f * sin(phase * 2f * PI.toFloat()).coerceAtLeast(0f))
    drawLine(Color(0xFFFEF3C7).copy(alpha = steamAlpha), Offset(38 * s, 30 * s), Offset(40 * s, 14 * s), 3.5f * s, StrokeCap.Round)
    drawLine(Color(0xFFFEF3C7).copy(alpha = 1f - steamAlpha * 0.6f), Offset(56 * s, 28 * s), Offset(54 * s, 12 * s), 3.5f * s, StrokeCap.Round)
    drawArc(Color(0xFFDC2626), -90f, 180f, false, Offset(62 * s, 46 * s), Size(20 * s, 18 * s), style = Stroke(6 * s, cap = StrokeCap.Round))
    drawRoundRect(Color(0xFFDC2626), Offset(24 * s, 36 * s), Size(46 * s, 44 * s), CornerRadius(12 * s))
    drawRoundRect(Color(0xFF78350F), Offset(24 * s, 36 * s), Size(46 * s, 12 * s), CornerRadius(6 * s))
    translate(top = bob * 0.5f) {
        drawRoundRect(Color(0xFFFFFBEB), Offset(33 * s, 33 * s), Size(11 * s, 8 * s), CornerRadius(3 * s))
        drawRoundRect(Color(0xFFFFFBEB), Offset(49 * s, 34 * s), Size(10 * s, 7 * s), CornerRadius(3 * s))
    }
    scale(1f, blink, Offset(40 * s, 60 * s)) { drawCircle(Color(0xFFFFFBEB), 3 * s, Offset(40 * s, 60 * s)) }
    scale(1f, blink, Offset(54 * s, 60 * s)) { drawCircle(Color(0xFFFFFBEB), 3 * s, Offset(54 * s, 60 * s)) }
}

private fun DrawScope.drawJingleOrb(s: Float, bob: Float, shimmer: Float) {
    bgGrad(Color(0xFF064E3B), Color(0xFF059669))
    drawLine(Color(0xFFFDE047), Offset(50 * s, 4 * s), Offset(50 * s, 24 * s), 3 * s)
    drawRoundRect(Color(0xFFFACC15), Offset(42 * s, 20 * s), Size(16 * s, 9 * s), CornerRadius(3 * s))
    translate(top = bob) {
        drawCircle(Color(0xFFEF4444), 28 * s, Offset(50 * s, 56 * s))
        drawPath(Path().apply { moveTo(24 * s, 54 * s); quadraticTo(50 * s, 42 * s, 76 * s, 54 * s) }, Color(0xFFFDE047), style = Stroke(4 * s))
        drawPath(Path().apply { moveTo(24 * s, 66 * s); quadraticTo(50 * s, 78 * s, 76 * s, 66 * s) }, Color(0xFFFDE047), style = Stroke(3.5f * s))
        drawCircle(Color.White.copy(alpha = 0.35f + 0.35f * (0.5f + 0.5f * shimmer)), 5 * s, Offset(38 * s, 43 * s))
    }
}

private fun DrawScope.drawPineWreath(s: Float) {
    bgGrad(Color(0xFF1C1917), Color(0xFF292524))
    val c = Offset(50 * s, 52 * s)
    drawCircle(Color(0xFF15803D), 28 * s, c, style = Stroke(14 * s))
    drawCircle(Color(0xFF22C55E), 28 * s, c, style = Stroke(5 * s))
    drawCircle(Color(0xFFEF4444), 4 * s, Offset(30 * s, 36 * s))
    drawCircle(Color(0xFFEF4444), 4 * s, Offset(70 * s, 36 * s))
    drawCircle(Color(0xFFEF4444), 4 * s, Offset(28 * s, 64 * s))
    drawCircle(Color(0xFFEF4444), 4 * s, Offset(72 * s, 64 * s))
    drawPath(Path().apply { moveTo(50 * s, 24 * s); lineTo(38 * s, 14 * s); lineTo(42 * s, 28 * s); close() }, Color(0xFFEF4444))
    drawPath(Path().apply { moveTo(50 * s, 24 * s); lineTo(62 * s, 14 * s); lineTo(58 * s, 28 * s); close() }, Color(0xFFEF4444))
    drawCircle(Color(0xFFDC2626), 5 * s, Offset(50 * s, 24 * s))
}

private fun DrawScope.drawCandyCane(s: Float) {
    bgGrad(Color(0xFF881337), Color(0xFFE11D48))
    val cane = Path().apply {
        moveTo(58 * s, 78 * s)
        lineTo(58 * s, 34 * s)
        cubicTo(58 * s, 16 * s, 30 * s, 16 * s, 30 * s, 34 * s)
    }
    drawPath(cane, Color.White, style = Stroke(14 * s, cap = StrokeCap.Round))
    drawPath(cane, Color(0xFFEF4444), style = Stroke(5 * s, cap = StrokeCap.Round))
    drawCircle(Color(0xFF16A34A), 10 * s, Offset(58 * s, 52 * s))
    drawCircle(Color(0xFFFACC15), 4 * s, Offset(58 * s, 52 * s))
}

private fun DrawScope.drawStarTree(s: Float) {
    bgGrad(Color(0xFF0C1445), Color(0xFF1E293B))
    drawRoundRect(Color(0xFF92400E), Offset(44 * s, 72 * s), Size(12 * s, 14 * s), CornerRadius(2 * s))
    drawPath(Path().apply { moveTo(50 * s, 42 * s); lineTo(20 * s, 74 * s); lineTo(80 * s, 74 * s); close() }, Color(0xFF15803D))
    drawPath(Path().apply { moveTo(50 * s, 28 * s); lineTo(26 * s, 56 * s); lineTo(74 * s, 56 * s); close() }, Color(0xFF16A34A))
    drawPath(Path().apply { moveTo(50 * s, 18 * s); lineTo(32 * s, 40 * s); lineTo(68 * s, 40 * s); close() }, Color(0xFF22C55E))
    drawCircle(Color(0xFFFACC15), 6 * s, Offset(50 * s, 14 * s))
    drawCircle(Color(0xFFEF4444), 3.5f * s, Offset(38 * s, 64 * s))
    drawCircle(Color(0xFF38BDF8), 3.5f * s, Offset(62 * s, 62 * s))
    drawCircle(Color(0xFFFACC15), 3.5f * s, Offset(52 * s, 48 * s))
}
