package com.example.ui.components

import androidx.compose.ui.graphics.compositeOver
import com.example.ui.components.mxMarquee
import androidx.compose.foundation.basicMarquee
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import com.example.ui.theme.Mx
import com.example.ui.theme.MxShape

// ---------------------------------------------------------------------------------------------
// Mixtape component kit. Everything here reads colours from [Mx] and shapes from [MxShape], so a
// screen that uses these pieces is automatically on-brand in every theme mode and palette.
// ---------------------------------------------------------------------------------------------

/**
 * Display type with an "aura": a soft halo in the brand colour (the playing song's colour while a song is on)
 * behind heavy white letters. It is the one expressive moment of the design; it is used for screen titles only.
 *
 * The halo is drawn with text shadows (no RenderEffect), so it looks the same on every Android version.
 * The two glow layers are hidden from accessibility, so TalkBack reads the title once.
 */
@Composable
fun AuraText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.displayMedium,
    glow: Color = MaterialTheme.colorScheme.primary,
    ink: Color = MaterialTheme.colorScheme.onBackground,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis
) {
    // On a light canvas a coloured halo only muddies the letters, so the glow is dark-theme only.
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Box(modifier = modifier) {
        if (dark) {
            // wide, soft bloom
            Text(
                text = text,
                style = style.copy(
                    color = glow,
                    shadow = Shadow(color = glow.copy(alpha = 0.80f), offset = Offset.Zero, blurRadius = 64f)
                ),
                maxLines = maxLines,
                overflow = overflow,
                modifier = Modifier.clearAndSetSemantics { }
            )
            // tight, hotter core right at the letter edges
            Text(
                text = text,
                style = style.copy(
                    color = glow,
                    shadow = Shadow(
                        color = lerp(glow, Color.White, 0.30f).copy(alpha = 0.90f),
                        offset = Offset.Zero,
                        blurRadius = 16f
                    )
                ),
                maxLines = maxLines,
                overflow = overflow,
                modifier = Modifier.clearAndSetSemantics { }
            )
        }
        Text(
            text = text,
            style = style.copy(color = ink),
            maxLines = maxLines,
            overflow = overflow
        )
    }
}

/**
 * Filter chip. Selected = filled with the brand colour, idle = a quiet slab. One shape (pill) and one height
 * everywhere so rows of chips (mood, browse, search categories) always line up.
 */
@Composable
fun MxChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null
) {
    val scheme = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (selected) scheme.primary else Mx.slabHigh,
        animationSpec = tween(200),
        label = "mx_chip_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) scheme.onPrimary else Mx.mist,
        animationSpec = tween(200),
        label = "mx_chip_fg"
    )
    Row(
        modifier = modifier
            .height(40.dp)
            .then(
                if (selected) Modifier.clip(MxShape.pill).background(bg)
                else Modifier.glassControl(MxShape.pill)
            )
            .semantics { this.selected = selected }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (leadingIcon != null) {
            Icon(imageVector = leadingIcon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold
            ),
            color = fg,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
}

enum class MxButtonStyle { Primary, Tonal, Ghost }

/** Pill button: [MxButtonStyle.Primary] is the one main action on a screen, Tonal and Ghost are secondary. */
@Composable
fun MxPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    style: MxButtonStyle = MxButtonStyle.Primary,
    height: Dp = 46.dp
) {
    val scheme = MaterialTheme.colorScheme
    val bg = when (style) {
        MxButtonStyle.Primary -> scheme.primary
        MxButtonStyle.Tonal -> Mx.slabHigh
        MxButtonStyle.Ghost -> Color.Transparent
    }
    val fg = when (style) {
        MxButtonStyle.Primary -> scheme.onPrimary
        else -> scheme.onSurface
    }
    Row(
        modifier = modifier
            .height(height)
            .pressScale(onClick = onClick)
            .then(
                if (style == MxButtonStyle.Primary) Modifier.clip(MxShape.pill).background(bg)
                else Modifier.glassControl(MxShape.pill)
            )
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp),
            color = fg,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
}

/** Small tonal pill that sits at the end of a section heading ("Play all", "See all"). */
@Composable
fun MxPillAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    Row(
        modifier = modifier
            .height(32.dp)
            .clip(MxShape.pill)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
            .clickable(onClick = onClick)
            .padding(start = if (icon != null) 10.dp else 14.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Mx.accentText,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = Mx.accentText,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
}

/** Heading of a block of content: a title, an optional one-line description, an optional action at the end. */
@Composable
fun MxSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    action: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 16.dp, top = 24.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = Mx.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Mx.mist,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                )
            }
        }
        if (action != null) {
            Spacer(Modifier.width(12.dp))
            action()
        }
    }
}

/** Solid Material 3 circle holding an icon: the leading mark of settings and list rows. No transparency. */
@Composable
fun MxIconBadge(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    tint: Color = MaterialTheme.colorScheme.primary
) {
    val scheme = MaterialTheme.colorScheme
    // three container roles, picked from the icon so each category keeps its own colour
    val (container, content) = when (Math.floorMod(icon.name.hashCode(), 3)) {
        0 -> scheme.primaryContainer to scheme.onPrimaryContainer
        1 -> scheme.secondaryContainer to scheme.onSecondaryContainer
        else -> scheme.tertiaryContainer to scheme.onTertiaryContainer
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(container.compositeOver(scheme.surface)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (tint == scheme.primary) content else tint,
            modifier = Modifier.size(size * 0.5f)
        )
    }
}

/** Empty list / empty library: says what is missing and what to do about it. */
@Composable
fun MxEmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 36.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(76.dp)
                .clip(MxShape.hero)
                .background(Mx.slabHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Mx.accentText,
                modifier = Modifier.size(34.dp)
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = Mx.ink,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = Mx.mist,
            textAlign = TextAlign.Center
        )
        if (action != null) {
            Spacer(Modifier.height(18.dp))
            action()
        }
    }
}
