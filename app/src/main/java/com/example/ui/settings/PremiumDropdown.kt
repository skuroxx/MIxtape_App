package com.example.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.example.ui.components.MxMotion
import com.example.ui.theme.Mx

// ---- the premium dropdown: one size, one look, one placement rule for every select control ------------------------
private val MenuMinWidth = 220.dp
private val MenuMaxWidth = 280.dp
private val MenuMaxHeight = 320.dp
private val MenuMinHeight = 120.dp
private val MenuEdgeMargin = 8.dp
private val MenuAnchorGap = 4.dp
private val MenuCorner = 14.dp

/**
 * The panel itself. It is a [Popup] positioned from the bounds of the composable it is placed inside, so place it inside
 * the selector (the value chip, the field), never inside a whole row or screen: see [PremiumDropdown], which does that.
 *
 * 220 to 280 dp wide (narrower on a narrow screen), at most 320 dp tall (less where the screen is shorter) and it
 * scrolls beyond that. Opens with a 150 ms fade and a small scale, closes in 100 ms. Back and an outside tap close it.
 * [maxHeightPx] is the room next to the selector when the caller knows it; otherwise the window's usable height is used.
 */
@Composable
fun SlideDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    alignEnd: Boolean = true,
    maxHeightPx: Int? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = expanded
    if (!visible.currentState && !visible.targetState) return

    val density = LocalDensity.current
    val view = LocalView.current
    val bars = WindowInsets.systemBars
    val topInset = bars.getTop(density)
    val bottomInset = bars.getBottom(density)
    val marginPx = with(density) { MenuEdgeMargin.roundToPx() }
    val gapPx = with(density) { MenuAnchorGap.roundToPx() }
    val position = remember(alignEnd, topInset, bottomInset, marginPx, gapPx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize
            ): IntOffset = computeMenuOffset(
                anchor = anchorBounds,
                window = windowSize,
                content = popupContentSize,
                alignRight = alignEnd == (layoutDirection == LayoutDirection.Ltr),
                margin = marginPx,
                gap = gapPx,
                topInset = topInset,
                bottomInset = bottomInset
            )
        }
    }

    val windowRoomPx = (view.rootView.height - topInset - bottomInset - 2 * marginPx).coerceAtLeast(0)
    val maxHeight: Dp = with(density) {
        (maxHeightPx ?: windowRoomPx).coerceAtMost(windowRoomPx)
            .coerceIn(MenuMinHeight.roundToPx(), MenuMaxHeight.roundToPx().coerceAtLeast(MenuMinHeight.roundToPx()))
            .toDp()
    }
    val maxWidth: Dp = minOf(MenuMaxWidth, with(density) { view.rootView.width.toDp() } - MenuEdgeMargin * 2)
    val minWidth: Dp = minOf(MenuMinWidth, maxWidth)
    val origin = TransformOrigin(if (alignEnd) 1f else 0f, 0f)

    Popup(
        popupPositionProvider = position,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true)
    ) {
        AnimatedVisibility(
            visibleState = visible,
            enter = fadeIn(tween(MxMotion.SMALL_MS)) +
                scaleIn(tween(MxMotion.SMALL_MS, easing = FastOutSlowInEasing), initialScale = 0.94f, transformOrigin = origin),
            exit = fadeOut(tween(100)) +
                scaleOut(tween(100, easing = FastOutSlowInEasing), targetScale = 0.96f, transformOrigin = origin)
        ) {
            Surface(
                shape = RoundedCornerShape(MenuCorner),
                // theme-aware charcoal: surfaceContainerHigh is the AMOLED panel colour in dark themes, light in light mode
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)),
                shadowElevation = 6.dp,
                modifier = modifier
            ) {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier
                        // outer to inner: clamp the width first, then size to the widest option inside that range
                        .widthIn(min = minWidth, max = maxWidth)
                        .width(IntrinsicSize.Max)
                        .heightIn(max = maxHeight)
                        .selectableGroup()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 4.dp),
                    content = content
                )
            }
        }
    }
}

/**
 * One option in a dropdown: compact (at least 40 dp), the label (and an optional one-line explanation underneath), an
 * optional leading swatch or icon, and a fixed slot on the right where the check mark sits when it is the selected one,
 * so every label lines up whether or not it is selected.
 */
@Composable
fun PremiumMenuItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    subtitleColor: androidx.compose.ui.graphics.Color = Mx.mist
) {
    val accent = Mx.accentText
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)
    ) {
        if (leading != null) {
            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) { leading() }
        }
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = when {
                    !enabled -> Mx.mist.copy(alpha = 0.6f)
                    selected -> accent
                    else -> Mx.ink
                },
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = subtitleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            if (selected) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/**
 * A select control: [anchor] is the visible selector (a value chip, a field) and the options open right under it.
 * The panel is measured against the selector, not against a whole row, so it sits beside the thing that was tapped
 * and is never taller than the room next to it. Choosing an option calls [onSelect] straight away and closes it.
 */
@Composable
fun <T> PremiumDropdown(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    options: List<T>,
    selected: T,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    optionSubtitle: (T) -> String? = { null },
    optionLeading: (@Composable (T) -> Unit)? = null,
    alignEnd: Boolean = true,
    anchor: @Composable () -> Unit
) {
    // The selector's position is only followed while the panel is open (the list cannot scroll then), so a list of many
    // dropdown rows does not recompose while it scrolls.
    var anchorBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val density = LocalDensity.current
    val view = LocalView.current
    val bars = WindowInsets.systemBars
    Box(
        modifier = modifier.then(
            if (expanded) Modifier.onGloballyPositioned { anchorBounds = it.boundsInWindow() } else Modifier
        )
    ) {
        anchor()
        val bounds = anchorBounds
        val room = if (expanded && bounds != null) {
            menuMaxHeightPx(
                anchorTop = bounds.top.toInt(),
                anchorBottom = bounds.bottom.toInt(),
                windowHeight = view.rootView.height,
                topInset = bars.getTop(density),
                bottomInset = bars.getBottom(density),
                margin = with(density) { MenuEdgeMargin.roundToPx() },
                gap = with(density) { MenuAnchorGap.roundToPx() },
                capPx = with(density) { MenuMaxHeight.roundToPx() },
                floorPx = with(density) { MenuMinHeight.roundToPx() }
            )
        } else null
        SlideDropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            alignEnd = alignEnd,
            maxHeightPx = room
        ) {
            options.forEach { option ->
                PremiumMenuItem(
                    label = optionLabel(option),
                    subtitle = optionSubtitle(option),
                    selected = option == selected,
                    leading = optionLeading?.let { lead -> { lead(option) } },
                    onClick = {
                        onDismissRequest()
                        onSelect(option)
                    }
                )
            }
        }
    }
}
