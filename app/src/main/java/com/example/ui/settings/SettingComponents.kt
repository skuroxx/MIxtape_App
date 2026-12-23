package com.example.ui.settings

import androidx.compose.material3.Slider
import androidx.compose.ui.draw.alpha
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.runtime.collectAsState
import com.example.R
import com.example.ui.components.MxIconBadge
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

/**
 * One setting. Flat (no box): icon tile, title, description, optional trailing control, a hairline underneath.
 *  - Long press shows everything about it: [detail] (or the full description) and, when it is unavailable, why.
 *  - [enabled] = false greys it out; tapping it explains what to switch off first ([disabledReason]).
 *  - When search sends you here, the row flashes (see [SettingsFocus]).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SettingRow(
    title: String,
    description: String? = null,
    leadingIcon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** Longer explanation shown on long press. Falls back to [description]. */
    detail: String? = null,
    /** Shown when an unavailable row is tapped: what to turn off (or on) to use this one. */
    disabledReason: String? = null,
    showDivider: Boolean = true
) {
    val material3Ui = com.example.ui.theme.LocalMaterial3Ui.current
    val rowShape = RoundedCornerShape(if (material3Ui) 16.dp else 20.dp)
    val context = androidx.compose.ui.platform.LocalContext.current
    var showDetail by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

    val bringIntoView = androidx.compose.runtime.remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    androidx.compose.runtime.DisposableEffect(title) {
        SettingsFocus.composed.add(title)
        SettingsFocus.requesters[title] = bringIntoView
        onDispose { SettingsFocus.composed.remove(title); SettingsFocus.requesters.remove(title) }
    }
    val flashing = SettingsFocus.highlight.collectAsState().value == title
    val flashColor by androidx.compose.animation.animateColorAsState(
        if (flashing) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.Transparent,
        androidx.compose.animation.core.tween(350),
        label = "settingFlash"
    )

    val hasDetails = !detail.isNullOrBlank() || !description.isNullOrBlank() || (!enabled && !disabledReason.isNullOrBlank())
    val tap: () -> Unit = when {
        !enabled -> { { android.widget.Toast.makeText(context, disabledReason ?: "Not available right now", android.widget.Toast.LENGTH_SHORT).show() } }
        onClick != null -> onClick
        else -> { {} }
    }

    Column(modifier = modifier.fillMaxWidth().bringIntoViewRequester(bringIntoView)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(rowShape)
                .background(flashColor)
                .then(
                    when {
                        // tappable (or unavailable and explaining itself): press feedback + long press for details
                        onClick != null || !enabled -> Modifier.pressScale(
                            pressedScale = 0.985f,
                            onLongClick = if (hasDetails) ({ showDetail = true }) else null,
                            onClick = tap
                        )
                        // information only: no press effect, but long press still shows the details
                        hasDetails -> Modifier.pointerInput(Unit) {
                            detectTapGestures(onLongPress = { showDetail = true })
                        }
                        else -> Modifier
                    }
                )
                .then(if (enabled) Modifier else Modifier.alpha(0.38f))   // greyed out while unavailable
                .heightIn(min = 64.dp)   // every row is at least as tall, so lists keep one rhythm whatever the text
                .padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                MxIconBadge(icon = leadingIcon, size = 38.dp)
                Spacer(modifier = Modifier.width(14.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Mx.ink,
                    maxLines = 2,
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
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = if (leadingIcon != null) 60.dp else 8.dp, end = 8.dp),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
            )
        }
    }

    if (showDetail) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showDetail = false },
            title = { Text(title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val body = detail?.takeIf { it.isNotBlank() } ?: description
                    if (!body.isNullOrBlank()) Text(body, style = MaterialTheme.typography.bodyMedium)
                    if (!enabled && !disabledReason.isNullOrBlank()) {
                        Text(
                            "Unavailable right now: $disabledReason",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { showDetail = false }) { Text("Close") }
            }
        )
    }
}

/** Plays the toggle feedback: a haptic tick and the system click sound, both only while tactile haptics are on. */
@Composable
fun rememberToggleFeedback(): () -> Unit {
    val tactile = com.example.ui.theme.LocalTactileHaptics.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val view = androidx.compose.ui.platform.LocalView.current
    return {
        if (tactile) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            view.playSoundEffect(android.view.SoundEffectConstants.CLICK)
        }
    }
}

/**
 * A switch whose thumb stretches into a pill while it is pressed and springs to the other side on release.
 * Purely visual + one gesture: the caller decides what a toggle does ([onToggle]).
 */
@Composable
fun StretchSwitch(
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val trackW = 52.dp
    val trackH = 32.dp
    val pad = 4.dp
    val thumbH = 24.dp
    val spring = androidx.compose.animation.core.spring<androidx.compose.ui.unit.Dp>(dampingRatio = 0.86f, stiffness = 520f)
    val thumbW by androidx.compose.animation.core.animateDpAsState(if (pressed && enabled) 36.dp else 24.dp, spring, label = "thumbW")
    val progress by androidx.compose.animation.core.animateFloatAsState(
        if (checked) 1f else 0f,
        androidx.compose.animation.core.spring(dampingRatio = 0.86f, stiffness = 420f),
        label = "thumbX"
    )
    val track by androidx.compose.animation.animateColorAsState(
        if (checked) MaterialTheme.colorScheme.primary else Mx.slabTop,
        androidx.compose.animation.core.tween(180), label = "track"
    )
    val thumb by androidx.compose.animation.animateColorAsState(
        if (checked) MaterialTheme.colorScheme.onPrimary else Mx.mist,
        androidx.compose.animation.core.tween(180), label = "thumb"
    )
    val x = pad + (trackW - pad * 2 - thumbW) * progress
    Box(
        modifier = modifier
            .size(trackW, trackH)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(track)
            .then(if (enabled) Modifier.alpha(1f) else Modifier.alpha(0.6f))
            .toggleable(
                value = checked,
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = androidx.compose.ui.semantics.Role.Switch,
                onValueChange = { onToggle() }
            )
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = x)
                .size(thumbW, thumbH)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(thumb)
        )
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
    enabled: Boolean = true,
    detail: String? = null,
    disabledReason: String? = null
) {
    val feedback = rememberToggleFeedback()
    val toggle = { feedback(); onCheckedChange(!checked) }
    SettingRow(
        title = title,
        description = description,
        leadingIcon = leadingIcon,
        enabled = enabled,
        detail = detail,
        disabledReason = disabledReason,
        onClick = toggle,
        trailing = { StretchSwitch(checked = checked, enabled = enabled, onToggle = toggle) },
        modifier = modifier
    )
}

/**
 * A row that opens a dropdown of [options]; the current choice is shown on the right as the selector. The options open
 * right under that value (see [PremiumDropdown]), not under the whole row, so the panel stays beside what was tapped.
 */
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
    enabled: Boolean = true,
    detail: String? = null,
    disabledReason: String? = null
) {
    var expanded by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val currentLabel = optionLabel(selected)
    SettingRow(
        title = title,
        description = description,
        leadingIcon = leadingIcon,
        enabled = enabled,
        detail = detail,
        disabledReason = disabledReason,
        // one panel at a time: a second tap while it is open (or closing) does nothing
        onClick = { if (!expanded) expanded = true },
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                role = androidx.compose.ui.semantics.Role.DropdownList
                stateDescription = currentLabel
            },
        trailing = {
            PremiumDropdown(
                expanded = expanded && enabled,
                onDismissRequest = { expanded = false },
                options = options,
                selected = selected,
                optionLabel = optionLabel,
                optionSubtitle = optionSubtitle,
                optionLeading = optionLeading,
                onSelect = onSelect
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = currentLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = Mx.accentText,
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = null,
                        tint = Mx.accentText
                    )
                }
            }
        }
    )
}

/**
 * A Material 3 slider setting. The value is kept locally while dragging and only saved when the finger lifts,
 * so a drag does not rewrite the settings store on every frame.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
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
    enabled: Boolean = true,
    /** Shown when the greyed-out slider is tapped: what to turn off (or on) first. */
    disabledReason: String? = null
) {
    var live by androidx.compose.runtime.remember(value) { androidx.compose.runtime.mutableFloatStateOf(value) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val bringIntoView = androidx.compose.runtime.remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    androidx.compose.runtime.DisposableEffect(title) {
        SettingsFocus.composed.add(title)
        SettingsFocus.requesters[title] = bringIntoView
        onDispose { SettingsFocus.composed.remove(title); SettingsFocus.requesters.remove(title) }
    }
    val flashing = SettingsFocus.highlight.collectAsState().value == title
    val flashColor by androidx.compose.animation.animateColorAsState(
        if (flashing) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.Transparent,
        androidx.compose.animation.core.tween(350), label = "sliderFlash"
    )
    var showDetail by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth().bringIntoViewRequester(bringIntoView)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(flashColor)
                .pressScale(
                    pressedScale = 0.99f,
                    onLongClick = { showDetail = true },
                    onClick = {
                        if (!enabled) android.widget.Toast.makeText(
                            context, disabledReason ?: "Not available right now", android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                )
                .then(if (enabled) Modifier else Modifier.alpha(0.38f))
                .padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (leadingIcon != null) {
                    MxIconBadge(icon = leadingIcon, size = 38.dp)
                    Spacer(Modifier.width(14.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Mx.ink
                    )
                    if (!description.isNullOrBlank()) {
                        Text(description, style = MaterialTheme.typography.bodySmall, color = Mx.mist, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
        HorizontalDivider(
            modifier = Modifier.padding(start = if (leadingIcon != null) 60.dp else 8.dp, end = 8.dp),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
        )
    }
    if (showDetail) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showDetail = false },
            title = { Text(title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!description.isNullOrBlank()) Text(description, style = MaterialTheme.typography.bodyMedium)
                    if (!enabled && !disabledReason.isNullOrBlank()) {
                        Text(
                            "Unavailable right now: $disabledReason",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { showDetail = false }) { Text("Close") } }
        )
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
    // A matte tonal slab with 20 dp corners: grouping comes from lightness, not from glass or borders.
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(MxShape.slab)
            .background(Mx.slab),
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
