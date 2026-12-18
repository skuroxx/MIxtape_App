package com.example.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Slider
import androidx.compose.ui.draw.alpha
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.MxIconBadge
import com.example.ui.components.GlassWeight
import com.example.ui.components.glassCard
import com.example.ui.components.glassControl
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.ColumnScope
import com.example.ui.components.pressScale
import com.example.ui.theme.Mx
import com.example.ui.theme.MxShape

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingSubscreenScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable (PaddingValues) -> Unit
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Mx.ink
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = Mx.ink
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        content = { padding ->
            // keep the last rows clear of the floating glass tab bar
            val navInset = WindowInsets.navigationBars
                .asPaddingValues().calculateBottomPadding()
            content(
                PaddingValues(
                    top = padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding() + navInset + 100.dp
                )
            )
        }
    )
}

@Composable
fun SettingCategoryHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    val material3Ui = com.example.ui.theme.LocalMaterial3Ui.current
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall.copy(
            fontFamily = com.example.ui.theme.MontserratFamily,
            fontWeight = FontWeight.ExtraBold
        ),
        color = if (material3Ui) MaterialTheme.colorScheme.primary else Mx.ink,
        modifier = modifier.padding(start = 10.dp, end = 8.dp, top = 10.dp, bottom = 4.dp)
    )
}

@Composable
fun SettingRow(
    title: String,
    description: String? = null,
    leadingIcon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val material3Ui = com.example.ui.theme.LocalMaterial3Ui.current
    val rowShape = if (material3Ui) androidx.compose.foundation.shape.RoundedCornerShape(20.dp) else androidx.compose.foundation.shape.RoundedCornerShape(26.dp)
    Surface(
        color = Color.Transparent,
        shape = rowShape,
        modifier = modifier
            .fillMaxWidth()
            // Glass UI: same translucent card + song-tinted hairline as Home (see MxGlass.kt)
            .glassCard(rowShape, GlassWeight.Regular)
            .then(if (onClick != null && enabled) Modifier.pressScale(pressedScale = 0.98f, onClick = onClick) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .then(if (enabled) Modifier else Modifier.alpha(0.38f))   // greyed out while unavailable
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                MxIconBadge(icon = leadingIcon, size = 40.dp)
                Spacer(modifier = Modifier.width(14.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Mx.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!description.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = Mx.mist,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (trailing != null) {
                Spacer(modifier = Modifier.width(8.dp))
                trailing()
            }
        }
    }
}

@Composable
fun SettingSwitchRow(
    title: String,
    description: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    leadingIcon: ImageVector? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    SettingRow(
        title = title,
        description = description,
        leadingIcon = leadingIcon,
        enabled = enabled,
        onClick = { onCheckedChange(!checked) },
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                    uncheckedThumbColor = Mx.mist,
                    uncheckedTrackColor = Mx.slabTop,
                    uncheckedBorderColor = Color.Transparent
                )
            )
        },
        modifier = modifier
    )
}

/**
 * Dropdown panel for every select control: it slides down and unrolls (220 ms, ease-out) and rolls back up faster (160 ms).
 * Opens under the anchor (above it when there is no room), aligned to its end or start edge. Same slot API as DropdownMenu.
 */
@Composable
fun SlideDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    alignEnd: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    val visible = androidx.compose.runtime.remember { androidx.compose.animation.core.MutableTransitionState(false) }
    visible.targetState = expanded
    if (!visible.currentState && !visible.targetState) return
    val position = androidx.compose.runtime.remember(alignEnd) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: androidx.compose.ui.unit.IntRect,
                windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                popupContentSize: androidx.compose.ui.unit.IntSize
            ): androidx.compose.ui.unit.IntOffset {
                val x = (if (alignEnd) anchorBounds.right - popupContentSize.width else anchorBounds.left)
                    .coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
                val below = anchorBounds.bottom
                val y = if (below + popupContentSize.height <= windowSize.height) below
                else (anchorBounds.top - popupContentSize.height).coerceAtLeast(0)
                return androidx.compose.ui.unit.IntOffset(x, y)
            }
        }
    }
    androidx.compose.ui.window.Popup(
        popupPositionProvider = position,
        onDismissRequest = onDismissRequest,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true)
    ) {
        androidx.compose.animation.AnimatedVisibility(
            visibleState = visible,
            enter = androidx.compose.animation.expandVertically(
                androidx.compose.animation.core.tween(220, easing = androidx.compose.animation.core.LinearOutSlowInEasing),
                expandFrom = Alignment.Top
            ) + androidx.compose.animation.slideInVertically(
                androidx.compose.animation.core.tween(220, easing = androidx.compose.animation.core.LinearOutSlowInEasing)
            ) { -it / 8 } + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(150)),
            exit = androidx.compose.animation.shrinkVertically(
                androidx.compose.animation.core.tween(160, easing = androidx.compose.animation.core.FastOutLinearInEasing),
                shrinkTowards = Alignment.Top
            ) + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120))
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                // theme-aware: a hard-coded near-black panel made the dark text invisible in light mode
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = androidx.compose.foundation.BorderStroke(
                    1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                ),
                shadowElevation = 10.dp,
                modifier = Modifier.padding(vertical = 4.dp).then(modifier)
            ) {
                Column(
                    modifier = Modifier
                        .width(androidx.compose.foundation.layout.IntrinsicSize.Max)
                        .widthIn(min = 160.dp)
                        .verticalScroll(androidx.compose.foundation.rememberScrollState())
                        .padding(vertical = 6.dp),
                    content = content
                )
            }
        }
    }
}

/** A row that opens a Material 3 dropdown menu of [options]; the current choice is shown on the right. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> SettingDropdownRow(
    title: String,
    description: String? = null,
    leadingIcon: ImageVector? = null,
    options: List<T>,
    selected: T,
    optionLabel: (T) -> String,
    optionSubtitle: (T) -> String? = { null },
    optionLeading: (@Composable (T) -> Unit)? = null,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    /** false = greyed out and not tappable (the setting is kept, it just cannot be used right now). */
    enabled: Boolean = true
) {
    var expanded by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Box(modifier = modifier.fillMaxWidth()) {
        SettingRow(
            title = title,
            description = description,
            leadingIcon = leadingIcon,
            enabled = enabled,
            onClick = { expanded = true },
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = optionLabel(selected),
                        style = MaterialTheme.typography.labelLarge,
                        color = Mx.accentText,
                        maxLines = 1
                    )
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = null,
                        tint = Mx.accentText
                    )
                }
            }
        )
        SlideDropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                optionLabel(option),
                                color = Mx.ink,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                            optionSubtitle(option)?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = Mx.mist)
                            }
                        }
                    },
                    leadingIcon = optionLeading?.let { lead -> { lead(option) } },
                    trailingIcon = if (isSelected) {
                        { Icon(Icons.Filled.Check, null, tint = Mx.accentText) }
                    } else null,
                    onClick = {
                        expanded = false
                        onSelect(option)
                    }
                )
            }
        }
    }
}

/**
 * A Material 3 slider setting. The value is kept locally while dragging and only saved when the finger lifts,
 * so a drag does not rewrite the settings store on every frame.
 */
@Composable
fun SettingSliderRow(
    title: String,
    description: String? = null,
    leadingIcon: ImageVector? = null,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    valueLabel: (Float) -> String,
    onValueChangeFinished: (Float) -> Unit,
    modifier: Modifier = Modifier,
    /** false = greyed out and not draggable (the saved value is kept). */
    enabled: Boolean = true
) {
    var live by androidx.compose.runtime.remember(value) { androidx.compose.runtime.mutableFloatStateOf(value) }
    Surface(
        color = Color.Transparent,
        shape = RoundedCornerShape(26.dp),
        modifier = modifier
            .fillMaxWidth()
            .glassCard(RoundedCornerShape(26.dp), GlassWeight.Regular)
            .then(if (enabled) Modifier else Modifier.alpha(0.38f))
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (leadingIcon != null) {
                    MxIconBadge(icon = leadingIcon, size = 40.dp)
                    Spacer(Modifier.width(14.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Mx.ink
                    )
                    if (!description.isNullOrBlank()) {
                        Text(description, style = MaterialTheme.typography.bodySmall, color = Mx.mist)
                    }
                }
                Text(
                    text = valueLabel(live),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = Mx.accentText
                )
            }
            Slider(
                value = live,
                onValueChange = { live = it },
                onValueChangeFinished = { onValueChangeFinished(live) },
                valueRange = valueRange,
                steps = steps,
                enabled = enabled
            )
        }
    }
}


/**
 * One glass card that holds several rows separated by hairlines, like the grouped Settings cards in the reference
 * (Accounts, Insights, Playback & UI). No blur: it is in-content glass (translucent gradient + hairline edge).
 */
@Composable
fun SettingGlassGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(30.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .glassCard(shape, GlassWeight.Regular),
        content = content
    )
}

/** Hairline between rows inside a [SettingGlassGroup], inset to start under the text, not under the icon tile. */
@Composable
fun SettingGlassDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 92.dp, end = 22.dp),
        thickness = 0.6.dp,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    )
}

/**
 * A flat row for use inside a [SettingGlassGroup]: glass icon tile, title + one-line description, optional trailing
 * content (defaults to a chevron when [onClick] is set and no trailing is given).
 */
@Composable
fun SettingGlassRow(
    title: String,
    description: String? = null,
    icon: ImageVector,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.pressScale(pressedScale = 0.985f, onClick = onClick) else Modifier)
            .padding(horizontal = 18.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MxIconBadge(icon = icon, size = 56.dp)
        Spacer(Modifier.width(18.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                color = Mx.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!description.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Mx.mist,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        } else if (onClick != null) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = Mx.ink,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}
