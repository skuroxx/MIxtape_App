package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import coil.compose.AsyncImage
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Background for Home / Search / Library: the theme background with a soft glow in the colour of the song that is
 * playing (MaterialTheme's primary IS the song colour while song colours are on, and it glides between songs).
 * Everything that is tinted with `MaterialTheme.colorScheme.primary` therefore follows the song, on every screen.
 */
fun Modifier.songGlow(tint: Color, strength: Float = 1f): Modifier = this.drawBehind {
    // radial bloom from the top-left corner + a long vertical fade
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(tint.copy(alpha = (0.42f * strength).coerceIn(0f, 1f)), Color.Transparent),
            center = Offset(size.width * 0.15f, 0f),
            radius = size.width * 1.15f
        )
    )
    drawRect(
        brush = Brush.verticalGradient(
            0f to tint.copy(alpha = (0.16f * strength).coerceIn(0f, 1f)),
            0.45f to Color.Transparent,
            endY = size.height
        )
    )
}

@Composable
fun SongTintedBackground(
    modifier: Modifier = Modifier,
    songPlaying: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val strength by animateFloatAsState(
        targetValue = if (songPlaying) 1f else 0.45f,
        animationSpec = tween(700),
        label = "song_tint_strength"
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .songGlow(MaterialTheme.colorScheme.primary, strength),
        content = content
    )
}

/**
 * The big title block shared by Home, Search, Library and Create, so the tabs open the same way: an aura-glow
 * display title, a one-line subtitle in the brand (or song) colour, and round buttons at the end.
 */
@Composable
fun LargeScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleColor: Color = MaterialTheme.colorScheme.primary,
    leading: (@Composable () -> Unit)? = null,
    applyStatusBarPadding: Boolean = true,
    enableAuraGlow: Boolean = true,
    /** Wraps the whole title block in a bordered liquid-glass panel (like the Home header). */
    glassPanel: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (applyStatusBarPadding) Modifier.statusBarsPadding() else Modifier)
            .then(
                if (glassPanel) {
                    Modifier
                        .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 6.dp)
                        .glassCard(RoundedCornerShape(28.dp), GlassWeight.Regular)
                        .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)
                } else {
                    Modifier.padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 8.dp)
                }
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(14.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            if (enableAuraGlow) {
                AuraText(
                    text = title,
                    style = MaterialTheme.typography.displayMedium
                )
            } else {
                Text(
                    text = title,
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    // lightened so small text keeps its contrast on black, whatever colour the song is
                    color = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) {
                        androidx.compose.ui.graphics.lerp(subtitleColor, Color.White, 0.4f)
                    } else {
                        subtitleColor
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = actions
        )
    }
}

/** Round button for header actions: presses in with a spring; [highlighted] fills it with the brand colour. */
@Composable
fun HeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.88f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "header_btn_scale"
    )
    val scheme = MaterialTheme.colorScheme
    // translucent, so the song glow behind the header shines through the button
    val bg by animateColorAsState(
        targetValue = if (highlighted) scheme.primary else scheme.onBackground.copy(alpha = if (pressed) 0.18f else 0.10f),
        animationSpec = tween(160),
        label = "header_btn_bg"
    )
    Box(
        modifier = modifier
            .size(42.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (highlighted) scheme.onPrimary else scheme.onBackground,
            modifier = Modifier.size(20.dp)
        )
    }
}

private val AvatarColors = listOf(0xFFE5484D, 0xFFF76B15, 0xFFE5A100, 0xFF30A46C, 0xFF12A594, 0xFF0091FF, 0xFF6E56CF, 0xFFD6409F).map { Color(it) }

/** Header button showing the user's first letter on a colour picked from their name (same name, same colour). Opens Settings. */
@Composable
fun UserInitialButton(name: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val n = name.trim().ifBlank { "Listener" }
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    // Material 3 tonal avatar: a solid primary ring (primary IS the playing song's colour, so the ring follows the
    // song and glides between songs), a small gap, then a tonal container disc with on-container initials.
    val ring = scheme.primary
    val container = androidx.compose.ui.graphics.lerp(scheme.surfaceContainerHighest, ring, if (dark) 0.30f else 0.22f)
    val onContainer = if (dark) androidx.compose.ui.graphics.lerp(ring, Color.White, 0.65f)
    else androidx.compose.ui.graphics.lerp(ring, Color.Black, 0.55f)
    Box(
        modifier = modifier
            .size(46.dp)
            .border(width = 2.5.dp, color = ring, shape = CircleShape)
            .padding(4.dp)
            .clip(CircleShape)
            .background(container)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = n.first().uppercase(),
            color = onContainer,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold)
        )
    }
}
