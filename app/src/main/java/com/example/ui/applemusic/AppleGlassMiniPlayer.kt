package com.example.ui.applemusic

import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassOptics
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass

private val MiniShape = RoundedCornerShape(28.dp)

/** Same construction as the glass styles already used by the dock: a clear lens, a hint of tint, a soft specular edge. */
private val MiniGlassStyle: GlassStyle = GlassStyle.clear.then {
    shape(MiniShape)
    backgroundColor(Color.Transparent)
    tint(Color.White.copy(alpha = 0.08f))
    specularIntensity(0.5f)
    ambientResponse(0.3f)
    edgeSoftness(1.dp)
    edgeShadow(Color.Black.copy(alpha = 0.10f))
    optics(
        GlassOptics.clear.copy(
            refractionStrength = 0.48f,
            refractionDisplacement = 14.dp,
            blurRadius = OpticalSizeValue.Fixed(6.dp)
        )
    )
}

/** A top-lit sheen over the glass, like light catching the upper edge. */
private val GlassSheen = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.14f), Color.Transparent, Color.White.copy(alpha = 0.05f))
)

/** Bright rim at the top, fading to almost nothing, with a small glint at the bottom: the "frosted edge". */
private val GlassRim = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.22f))
)

/**
 * Glassmorphic mini player: the content behind it is blurred and refracted through a Haze glass lens (Android 12+; a
 * smoked translucent surface on older versions), with a sheen, a gradient rim, a soft shadow and a thin progress line.
 *
 * @param hazeState the same [HazeState] that the content behind the player marks with `Modifier.hazeSource(hazeState)`.
 */
@Composable
fun AppleGlassMiniPlayer(
    state: AppleNowPlayingState,
    hazeState: HazeState,
    onClick: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val progress = if (state.durationMs > 0L) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
    val solid = com.example.ui.theme.LocalSolidMaterial.current
    val caps = com.example.ui.theme.rememberDeviceCapabilities()
    Box(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .shadow(20.dp, MiniShape, ambientColor = Color.Black.copy(alpha = 0.28f), spotColor = Color.Black.copy(alpha = 0.38f))
            .clip(MiniShape)
            .then(
                when {
                    solid -> Modifier.background(Color(0xFF1C1C1E))
                    caps.canUseRenderEffectBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                        Modifier.hazeGlass(input = HazeInput.Sources(state = hazeState), style = MiniGlassStyle)
                    else -> Modifier.background(Color(0xCC1C1C1E))
                }
            )
            .background(GlassSheen)
            .border(1.dp, GlassRim, MiniShape)
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Row(
            Modifier.fillMaxWidth().fillMaxHeight().padding(start = 8.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MiniArtwork(state)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                com.example.ui.components.SongTitleWithExplicit(
                    title = state.title,
                    isExplicit = state.isExplicit,
                    style = androidx.compose.ui.text.TextStyle(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = Color.White,
                    badgeSize = 14.dp,
                    badgeFontSize = 9.sp,
                    badgeContainerColor = Color.White.copy(alpha = 0.22f),
                    badgeContentColor = Color.White
                )
                Text(state.artist, color = Color.White.copy(alpha = 0.66f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            MiniButton(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pause" else "Play", 30, onTogglePlay)
            MiniButton(Icons.Rounded.FastForward, "Next", 30, onNext)
        }
        // Progress hairline along the bottom edge, inside the rim.
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 22.dp)
                .padding(bottom = 3.dp)
                .fillMaxWidth()
                .height(2.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f))
        ) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(Color.White.copy(alpha = 0.78f)))
        }
    }
}

@Composable
private fun MiniArtwork(state: AppleNowPlayingState) {
    // Shrinks a little while paused, echoing the big album card.
    val scale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1f else 0.9f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 300f),
        label = "mini_art_scale"
    )
    Box(
        Modifier
            .size(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.10f))
    ) {
        Crossfade(targetState = state.artwork, animationSpec = tween(400), label = "mini_art") { art ->
            if (art != null) {
                Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxHeight().fillMaxWidth())
            }
        }
    }
}

@Composable
private fun MiniButton(icon: ImageVector, description: String, iconSizeDp: Int, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.84f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 500f),
        label = "mini_btn_scale"
    )
    Box(
        Modifier
            .size(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Crossfade(targetState = icon, animationSpec = tween(150), label = "mini_btn_icon") { shown ->
            Icon(shown, contentDescription = description, tint = Color.White, modifier = Modifier.size(iconSizeDp.dp))
        }
    }
}
