package com.example.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.audio.eq.BypassModes
import com.example.audio.eq.EqProfile
import com.example.audio.eq.OutputKind
import com.example.audio.eq.archivedDeviceEqProfiles
import com.example.audio.eq.deviceEqProfiles
import com.example.audio.eq.eqProfileFor
import com.example.audio.eq.withDeviceEqProfile
import com.example.audio.eq.withDeviceEqProfileArchived
import com.example.audio.eq.withDeviceEqProfileRestored
import com.example.audio.eq.withEqProfile
import com.example.data.model.UserSettings
import com.example.player.SoundEngine
import com.example.player.dsp.EqPipeline
import com.example.player.dsp.OutputRouter
import com.example.ui.theme.Mx
import kotlin.math.roundToInt

/**
 * Everything about the sound's shape in one place: which profile follows which output, the equalizer and preset,
 * AutoEq headphone correction (with strength), the response graph, the custom parametric EQ, and diagnostics.
 */
@Composable
fun SoundEqSettingsScreen(
    settings: UserSettings,
    onUpdateSettings: (UserSettings) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { OutputRouter.start(context) }
    val detected by OutputRouter.kind.collectAsState()
    val deviceNames by OutputRouter.deviceNames.collectAsState()
    val latest by rememberUpdatedState(settings)
    val update by rememberUpdatedState(onUpdateSettings)

    // null = the shared "All outputs" profile; otherwise the output whose own profile is being edited.
    var slot by remember { mutableStateOf<OutputKind?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var showDiagnostics by remember { mutableStateOf(false) }

    val modes = BypassModes.active(settings.soundOriginalQuality, settings.bitPerfectDac, settings.soundPureDirect)
    val direct = modes.isNotEmpty()
    val savedModes = modes.filter { it != BypassModes.Mode.ORIGINAL_QUALITY }
    // Removing an output's own settings is confirmed first, and archived (not deleted) so it can be undone.
    var confirmRemove by remember { mutableStateOf<OutputKind?>(null) }
    var justRemoved by remember { mutableStateOf<OutputKind?>(null) }
    val hasOverride = slot == null || settings.deviceEqProfiles().containsKey(slot)
    val profile = settings.eqProfileFor(slot)
    val activeKind = if (settings.eqAutoSwitch) detected else OutputKind.fromKey(settings.eqManualOutput)
    val activeHasOwn = settings.deviceEqProfiles().containsKey(activeKind)

    fun edit(transform: (EqProfile) -> EqProfile) {
        val cur = latest
        update(cur.withEqProfile(slot, transform(cur.eqProfileFor(slot))))
    }

    confirmRemove?.let { kind ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Use the shared settings for ${kind.label}?") },
            text = {
                Text(
                    "${kind.label} will follow the shared settings. Its own EQ, AutoEq and custom bands are not deleted: " +
                        "they are kept in an archive, and you can bring them back with Undo or \"Restore previous settings\"."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    update(latest.withDeviceEqProfileArchived(kind))
                    justRemoved = kind
                    confirmRemove = null
                }) { Text("Use shared settings") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text("Keep ${kind.label}'s settings") } }
        )
    }

    SettingSubscreenScaffold(title = "Sound & EQ", onBack = onBack) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ------------------------------------------------------------------ original quality
            item { SettingCategoryHeader(title = "Audio mode") }
            if (direct) {
                item {
                    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            BypassModes.reason(modes) + ". EQ, per-output profiles, AutoEq, custom EQ, preamp, loudness levelling, " +
                                "crossfade, software volume and the audio visualizer are bypassed, so those controls below are greyed out. " +
                                "Everything you saved is still here and returns when you turn the mode off.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
            item {
                SettingSwitchRow(
                    title = "Original quality",
                    description = if (settings.soundOriginalQuality) "On: temporarily bypassing processing. Nothing saved is changed."
                    else "Off. Turn on to hear the untouched stream without changing any saved setting.",
                    leadingIcon = Icons.Default.HighQuality,
                    checked = settings.soundOriginalQuality,
                    onCheckedChange = { update(latest.copy(soundOriginalQuality = it)) }
                )
            }
            item {
                Text(
                    BypassModes.explain(BypassModes.Mode.ORIGINAL_QUALITY) + "\n\n" + BypassModes.differenceNote(),
                    style = MaterialTheme.typography.bodySmall,
                    color = Mx.mist,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
            if (savedModes.isNotEmpty()) {
                item {
                    Text(
                        "Also on, as your saved audio mode: ${BypassModes.labels(savedModes)}. " +
                            savedModes.joinToString(" ") { BypassModes.explain(it) },
                        style = MaterialTheme.typography.bodySmall,
                        color = Mx.mist,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
            }

            // ------------------------------------------------------------------ output profiles
            item { SettingCategoryHeader(title = "Output profiles") }
            item {
                SettingSwitchRow(
                    title = "Switch profile automatically",
                    description = "Detected output: ${detected.label}" +
                        (deviceNames.takeIf { it.isNotEmpty() }?.joinToString(prefix = " (", postfix = ")") ?: "") +
                        ". Mixtape loads that output's EQ whenever it changes.",
                    leadingIcon = Icons.Default.Headphones,
                    checked = settings.eqAutoSwitch,
                    onCheckedChange = { update(latest.copy(eqAutoSwitch = it)) }
                )
            }
            if (!settings.eqAutoSwitch) {
                item {
                    SettingDropdownRow(
                        title = "Use the profile for",
                        description = "Automatic switching is off, so this output's profile is always used",
                        leadingIcon = Icons.Default.Headphones,
                        options = OutputKind.values().toList(),
                        selected = OutputKind.fromKey(settings.eqManualOutput),
                        optionLabel = { it.label },
                        onSelect = { update(latest.copy(eqManualOutput = it.key)) }
                    )
                }
            }
            item {
                Text(
                    "Active now: ${activeKind.label} → " +
                        (if (activeHasOwn) "its own settings" else "the shared settings") +
                        if (direct) " (bypassed)" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = Mx.mist,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
            item {
                SettingDropdownRow(
                    title = "Edit settings for",
                    description = when {
                        slot == null -> "Shared by every output without its own settings"
                        hasOverride -> "${slot!!.label} has its own settings"
                        else -> "${slot!!.label} follows the shared settings"
                    },
                    leadingIcon = Icons.Default.Tune,
                    options = listOf<OutputKind?>(null) + OutputKind.values().toList(),
                    selected = slot,
                    optionLabel = { it?.label ?: "All outputs (shared)" },
                    onSelect = { slot = it }
                )
            }
            item {
                Text(
                    "The shared settings are only a fallback for outputs without their own settings. Changing them never " +
                        "overwrites an output's own settings, and an output's own settings never change the shared ones.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Mx.mist,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
            slot?.let { kind ->
                if (justRemoved == kind && !hasOverride) {
                    item {
                        Surface(color = Mx.slab, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                            androidx.compose.foundation.layout.Row(
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                modifier = Modifier.padding(start = 12.dp, end = 4.dp)
                            ) {
                                Text(
                                    "${kind.label} now uses the shared settings. Its own settings are archived.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Mx.ink,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    update(latest.withDeviceEqProfileRestored(kind))
                                    justRemoved = null
                                }) { Text("Undo") }
                            }
                        }
                    }
                }
                item {
                    if (hasOverride) {
                        SettingRow(
                            title = "Use the shared settings for ${kind.label}",
                            description = "Asks first. ${kind.label}'s own settings are archived, not deleted, and can be restored.",
                            leadingIcon = Icons.Default.Delete,
                            onClick = { confirmRemove = kind }
                        )
                    } else {
                        SettingRow(
                            title = "Customize for ${kind.label}",
                            description = "Starts as a copy of the shared settings",
                            leadingIcon = Icons.Default.Add,
                            onClick = { update(latest.withDeviceEqProfile(kind, latest.eqProfileFor(null))) }
                        )
                    }
                }
                if (!hasOverride && settings.archivedDeviceEqProfiles().containsKey(kind)) {
                    item {
                        SettingRow(
                            title = "Restore ${kind.label}'s previous settings",
                            description = "Brings back the settings it had before it switched to the shared ones",
                            leadingIcon = Icons.Default.Restore,
                            onClick = {
                                update(latest.withDeviceEqProfileRestored(kind))
                                justRemoved = null
                            }
                        )
                    }
                }
            }

            if (hasOverride) {
                // -------------------------------------------------------------- equalizer
                item { SettingCategoryHeader(title = "Equalizer") }
                item {
                    SettingSwitchRow(
                        title = "Equalizer",
                        description = BypassModes.offWhile(modes)
                            ?: "Shape the sound with a preset curve. Works with every format, Opus and AAC included.",
                        leadingIcon = Icons.Default.Equalizer,
                        enabled = !direct,
                        checked = profile.eqEnabled,
                        onCheckedChange = { on -> edit { it.copy(eqEnabled = on) } }
                    )
                }
                item {
                    val presets = SoundEngine.presetNames
                    SettingDropdownRow(
                        title = "EQ preset",
                        description = BypassModes.offWhile(modes) ?: "Profile: ${profile.eqPreset}",
                        leadingIcon = Icons.Default.Tune,
                        options = presets,
                        selected = profile.eqPreset.takeIf { it in presets } ?: presets.first(),
                        optionLabel = { it },
                        onSelect = { p -> edit { it.copy(eqPreset = p, eqEnabled = true) } },
                        enabled = !direct
                    )
                }
                item {
                    SettingSliderRow(
                        title = "Preamp",
                        description = BypassModes.offWhile(modes) ?: "Raise (+) with a loudness boost or lower (-) the whole signal before the output",
                        leadingIcon = Icons.AutoMirrored.Filled.VolumeUp,
                        value = profile.preampDb,
                        valueRange = -12f..12f,
                        steps = 23,
                        valueLabel = { String.format(java.util.Locale.US, "%+.0f dB", it) },
                        onValueChangeFinished = { v -> edit { it.copy(preampDb = v.roundToInt().toFloat()) } },
                        enabled = !direct
                    )
                }

                // -------------------------------------------------------------- AutoEq
                item { SettingCategoryHeader(title = "Headphone correction (AutoEq)") }
                item { AutoEqPanel(profile = profile, direct = direct, edit = { t -> edit(t) }, bypass = modes) }

                // -------------------------------------------------------------- graph
                item { SettingCategoryHeader(title = "Frequency response") }
                item { EqResponseSection(profile = profile, direct = direct, bypass = modes) }

                // -------------------------------------------------------------- custom EQ
                item { SettingCategoryHeader(title = "Custom parametric EQ") }
                item {
                    CustomEqEditor(
                        profile = profile,
                        direct = direct,
                        appliedEqText = { EqPipeline.effective(profile.resolve(), 0f, direct).toText() },
                        edit = { t -> edit(t) },
                        onMessage = { message = it }
                    )
                }
                message?.let { m ->
                    item {
                        Text(m, style = MaterialTheme.typography.bodySmall, color = Mx.mist, modifier = Modifier.padding(horizontal = 8.dp))
                    }
                }
            }

            // ------------------------------------------------------------------ diagnostics
            item { SettingCategoryHeader(title = "Advanced") }
            item {
                SettingRow(
                    title = "Audio diagnostics",
                    description = if (showDiagnostics) "Tap to hide" else "Output route, DSP state and the active signal path. Tap to show.",
                    leadingIcon = Icons.Default.Tune,
                    onClick = { showDiagnostics = !showDiagnostics }
                )
            }
            if (showDiagnostics) {
                item { AudioDiagnosticsPanel(settings = settings) }
            }
        }
    }
}
