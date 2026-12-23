package com.example.ui.settings

import androidx.compose.ui.graphics.luminance
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.SurroundSound
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.ExperimentalSettings
import com.example.data.model.FluidStereoIntensity
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import com.example.data.model.FluidStereoMode
import com.example.player.FluidOrbit
import kotlin.math.cos
import kotlin.math.sin
import com.example.data.model.SkullCrusherIntensity
import com.example.data.model.UserSettings
import com.example.player.ExperimentalAudioEngine
import com.example.player.FluidStereoController
import com.example.player.SpatialAudioController
import java.util.Locale
import kotlin.math.roundToInt

private enum class ExperimentalWarningType {
    FLUID_STEREO,
    SPATIAL_AUDIO,
    SKULL_CRUSHER
}

@Composable
fun ExperimentalSettingsScreen(
    settings: UserSettings,
    onUpdateSettings: ((UserSettings) -> UserSettings) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val exp: ExperimentalSettings = settings.experimental

    val hasRotationSensor = remember(context) { FluidStereoController.isSupported(context) }
    var spatialSupport by remember(context, exp.spatialAudioEnabled, exp.masterEnabled) {
        mutableStateOf(SpatialAudioController.checkSupport(context))
    }

    // Local draft states for smooth 60fps live slider dragging; persisted onValueChangeFinished
    var spatialWidthDraft by remember { mutableFloatStateOf(exp.spatialWidth) }
    var bassLevelDraft by remember { mutableFloatStateOf(exp.skullCrusherBassLevel) }

    var flowSpeedDraft by remember { mutableFloatStateOf(exp.fluidFlowSpeed) }

    LaunchedEffect(exp.fluidFlowSpeed) { flowSpeedDraft = exp.fluidFlowSpeed }
    LaunchedEffect(exp.spatialWidth) { spatialWidthDraft = exp.spatialWidth }
    LaunchedEffect(exp.skullCrusherBassLevel) { bassLevelDraft = exp.skullCrusherBassLevel }

    var pendingWarning by remember { mutableStateOf<ExperimentalWarningType?>(null) }
    var spatialUnsupportedDialog by remember { mutableStateOf<String?>(null) }

    fun updateExp(transform: (ExperimentalSettings) -> ExperimentalSettings) {
        onUpdateSettings { current ->
            current.copy(experimental = transform(current.experimental))
        }
    }

    SettingsFocusEffect(null)
    SettingSubscreenScaffold(
        title = "Experimental Features",
        onBack = onBack
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Section warning — always visible at top
            Surface(
                color = if (lightUi()) Color(0xFFFFE9E9) else Color(0xFF2B1618),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, Color(0xFFFF5252).copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = if (lightUi()) Color(0xFFB3261E) else Color(0xFFFF7A7A),
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "These features are under active development and may behave unexpectedly. They can drain battery faster, cause audio distortion, or behave differently across devices. Use at your own risk. You can turn them off anytime.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (lightUi()) Color(0xFF5C1414) else Color(0xFFFFD6D6)
                    )
                }
            }

            // Master switch
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Science,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = "Experimental Features",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (settings.soundOriginalQuality) {
                                    "Off while Original quality is on (your saved choices are kept)"
                                } else if (exp.masterEnabled) {
                                    "Master switch active — toggle off to disable all at once"
                                } else {
                                    "All experimental features are currently off"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    val masterFeedback = rememberToggleFeedback()
                    val masterContext = androidx.compose.ui.platform.LocalContext.current
                    Box(
                        modifier = Modifier.then(
                            if (settings.soundOriginalQuality) Modifier.clickable {
                                android.widget.Toast.makeText(
                                    masterContext, "Turn off Original quality in Sound & EQ first.", android.widget.Toast.LENGTH_SHORT
                                ).show()
                            } else Modifier
                        )
                    ) {
                        StretchSwitch(
                            checked = exp.masterEnabled,
                            enabled = !settings.soundOriginalQuality,
                            onToggle = { masterFeedback(); updateExp { it.copy(masterEnabled = !exp.masterEnabled) } }
                        )
                    }
                }
            }

            // Multi-feature banner (Material Bolt icon, no emojis)
            AnimatedVisibility(visible = exp.activeFeatureCount >= 2) {
                Surface(
                    color = if (lightUi()) Color(0xFFFFF2D9) else Color(0xFF2A2212),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color(0xFFFFB74D).copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bolt,
                            contentDescription = null,
                            tint = if (lightUi()) Color(0xFF7A5200) else Color(0xFFFFD580),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Multiple experimental features active — expect faster battery drain.",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (lightUi()) Color(0xFF5C3D00) else Color(0xFFFFD580)
                        )
                    }
                }
            }

            // OPTION 1: Fluid Stereo. Dropdown picks the mode: 3D Fluid (default, no sensor) or Tilt Motion (gyro)
            val fluid3d = exp.fluidStereoMode == FluidStereoMode.FLUID_3D
            ExperimentalFeatureCard(
                icon = Icons.Default.Waves,
                title = "Fluid Stereo: Sound That Flows",
                description = if (fluid3d) {
                    "Wraps your music in a smooth, flowing 3D surround. The sound drifts around your head like liquid. No gyro or sensor needed. Best experienced with headphones."
                } else {
                    "Uses your phone's motion sensors to gently pan the music left and right as you tilt your device. This is motion-reactive stereo panning, not true 3D surround."
                },
                checked = exp.isFluidStereoActive,
                enabled = exp.masterEnabled && !settings.soundOriginalQuality,
                disabledReason = if (!exp.masterEnabled) "Turn on the Experimental master switch first." else "Turn off Original quality in Sound & EQ first.",
                statusNote = if (exp.isFluidStereoActive) "Active mode: ${exp.fluidStereoMode.label}" else null,
                unsupportedNote = if (!fluid3d && !hasRotationSensor) {
                    "Tilt Motion is unavailable: this device has no rotation vector sensor. Switch to 3D Fluid."
                } else null,
                onCheckedChange = { wantOn ->
                    if (wantOn) {
                        if (!exp.fluidStereoWarningAck) {
                            pendingWarning = ExperimentalWarningType.FLUID_STEREO
                        } else {
                            updateExp { it.copy(fluidStereoEnabled = true) }
                        }
                    } else {
                        updateExp { it.copy(fluidStereoEnabled = false) }
                    }
                }
            ) {
                // The mode picker is always visible so the choice can be made before switching the feature on
                Spacer(modifier = Modifier.height(12.dp))
                FluidModeDropdown(
                    selected = exp.fluidStereoMode,
                    hasSensor = hasRotationSensor,
                    enabled = exp.masterEnabled && !settings.soundOriginalQuality,
                    onSelect = { mode -> updateExp { it.copy(fluidStereoMode = mode) } }
                )

                AnimatedVisibility(visible = exp.isFluidStereoActive) {
                    Column(modifier = Modifier.padding(top = 14.dp)) {
                        if (fluid3d) {
                            FluidOrbitVisualizer(
                                speed = flowSpeedDraft,
                                amount = exp.fluidStereoIntensity.maxPan,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(168.dp)
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                        }

                        Text(
                            text = if (fluid3d) "Sweep range" else "Intensity",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            FluidStereoIntensity.entries.forEachIndexed { index, level ->
                                SegmentedButton(
                                    selected = exp.fluidStereoIntensity == level,
                                    onClick = {
                                        updateExp { it.copy(fluidStereoIntensity = level) }
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = FluidStereoIntensity.entries.size
                                    )
                                ) {
                                    Text(level.label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                }
                            }
                        }
                        if (fluid3d) {
                            Text(
                                text = "Subtle stays in front of you, Medium reaches your sides, Strong flows all the way around.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp)
                            )

                            Spacer(modifier = Modifier.height(14.dp))
                            val speedLabel = when {
                                flowSpeedDraft < 0.25f -> "Slow drift"
                                flowSpeedDraft < 0.65f -> "Flowing"
                                else -> "Rapid swirl"
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Flow speed",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = speedLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Slider(
                                value = flowSpeedDraft,
                                onValueChange = { value ->
                                    val clamped = value.coerceIn(0f, 1f)
                                    flowSpeedDraft = clamped
                                    ExperimentalAudioEngine.update(exp.copy(fluidFlowSpeed = clamped))
                                },
                                onValueChangeFinished = {
                                    updateExp { it.copy(fluidFlowSpeed = flowSpeedDraft) }
                                },
                                valueRange = 0f..1f,
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary
                                )
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Slow", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("Rapid", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            // OPTION 2 — 3D Spatial Audio + Live Spatial Width Slider
            val spatialUnsupportedReason = (spatialSupport as? SpatialAudioController.SupportResult.Unsupported)?.reason
            val spatialStatusBadge = when (val s = spatialSupport) {
                is SpatialAudioController.SupportResult.Supported ->
                    if (s.systemSpatializerBypassed) "Active engine: 3D Binaural DSP only. Android's system Spatializer is kept out for Mixtape so the audio is not spatialised twice"
                    else "Active engine: Mixtape 3D Binaural Surround DSP"
                is SpatialAudioController.SupportResult.Unsupported -> null
            }

            ExperimentalFeatureCard(
                icon = Icons.Default.SurroundSound,
                title = "3D Spatial Audio — Sound All Around You",
                description = "Creates an immersive 3D surround soundstage around your head when wearing wired, USB, or Bluetooth headphones. Uses Mixtape's built-in 3D Binaural DSP. Android's system Spatializer is kept out for Mixtape while it runs, so the audio is never spatialised twice. Speaker output will not spatialize.",
                checked = exp.isSpatialAudioActive,
                enabled = exp.masterEnabled && !settings.soundOriginalQuality,
                disabledReason = if (!exp.masterEnabled) "Turn on the Experimental master switch first." else "Turn off Original quality in Sound & EQ first.",
                statusNote = if (exp.isSpatialAudioActive) spatialStatusBadge else null,
                unsupportedNote = spatialUnsupportedReason,
                onCheckedChange = { wantOn ->
                    if (wantOn) {
                        val latestCheck = SpatialAudioController.checkSupport(context)
                        spatialSupport = latestCheck
                        if (latestCheck is SpatialAudioController.SupportResult.Unsupported) {
                            spatialUnsupportedDialog = latestCheck.reason
                            updateExp { it.copy(spatialAudioEnabled = false) }
                        } else if (!exp.spatialAudioWarningAck) {
                            pendingWarning = ExperimentalWarningType.SPATIAL_AUDIO
                        } else {
                            updateExp { it.copy(spatialAudioEnabled = true) }
                        }
                    } else {
                        updateExp { it.copy(spatialAudioEnabled = false) }
                    }
                }
            ) {
                AnimatedVisibility(visible = exp.isSpatialAudioActive) {
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        val widthPct = (spatialWidthDraft * 100f).roundToInt()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "3D Spatial Width",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "$widthPct%",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Slider(
                            value = spatialWidthDraft,
                            onValueChange = { value ->
                                val clamped = value.coerceIn(0f, 1f)
                                spatialWidthDraft = clamped
                                ExperimentalAudioEngine.update(exp.copy(spatialWidth = clamped))
                            },
                            onValueChangeFinished = {
                                updateExp { it.copy(spatialWidth = spatialWidthDraft) }
                            },
                            valueRange = 0f..1f,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary
                            )
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Subtle", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Wide", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("360°", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // OPTION 3 — Skull Crusher + Presets + Live Bass Boost Slider
            ExperimentalFeatureCard(
                icon = Icons.Default.GraphicEq,
                title = "Skull Crusher — Extreme Bass",
                description = "Pushes deep sub-bass and kick punch to the limit while cutting low-mid mud and sharpening vocals and instruments so voices stay crystal clear. Works only inside this app. Other apps are unaffected.",
                checked = exp.isSkullCrusherActive,
                enabled = exp.masterEnabled && !settings.soundOriginalQuality,
                disabledReason = if (!exp.masterEnabled) "Turn on the Experimental master switch first." else "Turn off Original quality in Sound & EQ first.",
                statusNote = null,
                unsupportedNote = null,
                onCheckedChange = { wantOn ->
                    if (wantOn) {
                        if (!exp.skullCrusherWarningAck) {
                            pendingWarning = ExperimentalWarningType.SKULL_CRUSHER
                        } else {
                            updateExp { it.copy(skullCrusherEnabled = true) }
                        }
                    } else {
                        updateExp { it.copy(skullCrusherEnabled = false) }
                    }
                }
            ) {
                AnimatedVisibility(visible = exp.isSkullCrusherActive) {
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        Text(
                            text = "Preset",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                        val activePreset = SkullCrusherIntensity.nearestForLevel(bassLevelDraft)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SkullCrusherIntensity.entries.forEachIndexed { index, level ->
                                SegmentedButton(
                                    selected = activePreset == level,
                                    onClick = {
                                        bassLevelDraft = level.defaultLevel
                                        val updated = exp.copy(
                                            skullCrusherIntensity = level,
                                            skullCrusherBassLevel = level.defaultLevel
                                        )
                                        ExperimentalAudioEngine.update(updated)
                                        updateExp {
                                            it.copy(
                                                skullCrusherIntensity = level,
                                                skullCrusherBassLevel = level.defaultLevel
                                            )
                                        }
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = SkullCrusherIntensity.entries.size
                                    ),
                                    icon = {
                                        if (level == SkullCrusherIntensity.MAXIMUM) {
                                            Icon(
                                                imageVector = Icons.Default.Whatshot,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                ) {
                                    Text(level.label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        val bassPct = (bassLevelDraft * 100f).roundToInt()
                        val subGainDb = 3.5f + 13.0f * bassLevelDraft
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Live Bass Boost",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = String.format(Locale.US, "%d%% (+%.1f dB)", bassPct, subGainDb),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Slider(
                            value = bassLevelDraft,
                            onValueChange = { value ->
                                val clamped = value.coerceIn(0f, 1f)
                                bassLevelDraft = clamped
                                val nearest = SkullCrusherIntensity.nearestForLevel(clamped)
                                ExperimentalAudioEngine.update(
                                    exp.copy(
                                        skullCrusherIntensity = nearest,
                                        skullCrusherBassLevel = clamped
                                    )
                                )
                            },
                            onValueChangeFinished = {
                                val nearest = SkullCrusherIntensity.nearestForLevel(bassLevelDraft)
                                updateExp {
                                    it.copy(
                                        skullCrusherIntensity = nearest,
                                        skullCrusherBassLevel = bassLevelDraft
                                    )
                                }
                            },
                            valueRange = 0f..1f,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary
                            )
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Warm", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Heavy", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Extreme", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    // First-enable warning dialogs (Material icons, zero emojis)
    when (pendingWarning) {
        ExperimentalWarningType.FLUID_STEREO -> {
            ExperimentalWarningDialog(
                icon = Icons.Default.Waves,
                title = "Fluid Stereo Warning",
                body = "• 3D Fluid slowly moves the whole mix around your head. It can feel disorienting at first, so start with Subtle.\n" +
                    "• Best with headphones; speaker output will sound odd.\n" +
                    "• Tilt Motion (optional) uses your phone's rotation sensor continuously and increases battery drain.\n" +
                    "• Not recommended while walking, driving, or operating machinery.\n\n" +
                    "Enable Fluid Stereo anyway?",
                confirmText = "I understand",
                onConfirm = {
                    pendingWarning = null
                    updateExp { it.copy(fluidStereoEnabled = true, fluidStereoWarningAck = true) }
                    Toast.makeText(
                        context,
                        if (exp.fluidStereoMode == FluidStereoMode.FLUID_3D) {
                            "Put on headphones and press play. The sound will start to flow around you."
                        } else {
                            "Tilt your phone slowly to feel the sound move."
                        },
                        Toast.LENGTH_LONG
                    ).show()
                },
                onDismiss = { pendingWarning = null }
            )
        }

        ExperimentalWarningType.SPATIAL_AUDIO -> {
            ExperimentalWarningDialog(
                icon = Icons.Default.Headphones,
                title = "3D Spatial Audio Warning",
                body = "• Designed for wired, USB, or Bluetooth headphones.\n" +
                    "• Disconnecting headphones will automatically turn the effect off.\n" +
                    "• May interact with external system equalizers or Dolby Atmos settings.\n\n" +
                    "Enable 3D Spatial Audio anyway?",
                confirmText = "I understand",
                onConfirm = {
                    pendingWarning = null
                    updateExp { it.copy(spatialAudioEnabled = true, spatialAudioWarningAck = true) }
                },
                onDismiss = { pendingWarning = null }
            )
        }

        ExperimentalWarningType.SKULL_CRUSHER -> {
            ExperimentalWarningDialog(
                icon = Icons.Default.Warning,
                title = "Skull Crusher Warning",
                body = "• Significantly increases sub-bass and punch — can damage hearing and speakers at high volume levels.\n" +
                    "• Maximum setting can stress or permanently damage small phone speakers. Use headphones or external speakers.\n" +
                    "• Turn down your volume before enabling.\n\n" +
                    "I understand the risks — enable Skull Crusher.",
                confirmText = "I understand",
                onConfirm = {
                    pendingWarning = null
                    updateExp { it.copy(skullCrusherEnabled = true, skullCrusherWarningAck = true) }
                },
                onDismiss = { pendingWarning = null }
            )
        }

        null -> Unit
    }

    // Headphones required dialog for 3D Spatial Audio
    spatialUnsupportedDialog?.let { reason ->
        AlertDialog(
            onDismissRequest = { spatialUnsupportedDialog = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            icon = {
                Icon(
                    imageVector = Icons.Default.Headphones,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("Headphones Required", fontWeight = FontWeight.Bold) },
            text = { Text(reason) },
            confirmButton = {
                TextButton(onClick = { spatialUnsupportedDialog = null }) {
                    Text("OK", fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }
}

@Composable
private fun ExperimentalFeatureCard(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    statusNote: String?,
    unsupportedNote: String?,
    onCheckedChange: (Boolean) -> Unit,
    /** Shown when the greyed-out card is tapped: what to switch on / off first. */
    disabledReason: String? = null,
    extraContent: @Composable () -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val feedback = rememberToggleFeedback()
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
        modifier = Modifier.fillMaxWidth().settingAnchor(title).then(
            if (enabled) Modifier else Modifier.clickable {
                android.widget.Toast.makeText(context, disabledReason ?: "Not available right now", android.widget.Toast.LENGTH_SHORT).show()
            }
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 0.14f else 0.06f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (enabled) MaterialTheme.colorScheme.primary else Color(0xFF666666),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (enabled) MaterialTheme.colorScheme.onSurface else Color(0xFF888888)
                    )
                }
                StretchSwitch(
                    checked = checked,
                    enabled = enabled,
                    onToggle = { feedback(); onCheckedChange(!checked) }
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (statusNote != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = statusNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (unsupportedNote != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = unsupportedNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFFF8A80)
                )
            }
            extraContent()
        }
    }
}

@Composable
private fun ExperimentalWarningDialog(
    icon: ImageVector,
    title: String,
    body: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        icon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color(0xFFFF7A7A)
            )
        },
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = { Text(body, style = MaterialTheme.typography.bodySmall) },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text(confirmText, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}


private fun fluidModeIcon(mode: FluidStereoMode): ImageVector = when (mode) {
    FluidStereoMode.FLUID_3D -> Icons.Default.ScreenRotation
    FluidStereoMode.TILT_MOTION -> Icons.Default.ScreenRotation
}

/** Material 3 exposed dropdown that picks how Fluid Stereo moves the sound. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FluidModeDropdown(
    selected: FluidStereoMode,
    hasSensor: Boolean,
    enabled: Boolean,
    onSelect: (FluidStereoMode) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val primary = MaterialTheme.colorScheme.primary

    ExposedDropdownMenuBox(
        expanded = expanded && enabled,
        onExpandedChange = { if (enabled) expanded = it }
    ) {
        OutlinedTextField(
            value = selected.label,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            singleLine = true,
            label = { Text("Mode") },
            leadingIcon = { Icon(fluidModeIcon(selected), contentDescription = null) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded && enabled) },
            supportingText = { Text(selected.tagline) },
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                disabledTextColor = Color(0xFF888888),
                focusedBorderColor = primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f),
                focusedLabelColor = primary,
                unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                focusedLeadingIconColor = primary,
                unfocusedLeadingIconColor = primary,
                focusedTrailingIconColor = primary,
                unfocusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                focusedSupportingTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unfocusedSupportingTextColor = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled)
                .fillMaxWidth()
        )
        // Opens right under the field, 220 to 280 dp wide, lined up with its left edge (same panel as every other select).
        SlideDropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false },
            alignEnd = false
        ) {
            FluidStereoMode.entries.forEach { mode ->
                val available = !mode.needsSensor || hasSensor
                PremiumMenuItem(
                    label = mode.label,
                    subtitle = if (available) mode.tagline else "Not available: no rotation sensor on this device.",
                    subtitleColor = if (available) MaterialTheme.colorScheme.onSurfaceVariant else Color(0xFFFF8A80),
                    selected = mode == selected,
                    enabled = available,
                    leading = {
                        Icon(
                            imageVector = fluidModeIcon(mode),
                            contentDescription = null,
                            tint = if (available) primary else Color(0xFF666666),
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(mode)
                    }
                )
            }
        }
    }
}

/**
 * Top-down view of your head with the sound orbiting it. While music plays it follows the real audio engine
 * (what you hear); otherwise it runs the same path as a preview.
 */
@Composable
private fun FluidOrbitVisualizer(
    speed: Float,
    amount: Float,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val speedNow by rememberUpdatedState(speed)
    val amountNow by rememberUpdatedState(amount)
    val orbit = remember { FluidOrbit() }
    val trail = remember { FloatArray(TRAIL_LENGTH) }
    var azimuth by remember { mutableFloatStateOf(0f) }
    var live by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                val dt = if (last == 0L) 0.0 else ((now - last) / 1_000_000_000.0).coerceAtMost(0.1)
                last = now
                val fresh = System.nanoTime() - ExperimentalAudioEngine.fluidOrbitUpdatedNanos < 400_000_000L
                live = fresh
                azimuth = if (fresh) {
                    ExperimentalAudioEngine.fluidOrbitAzimuth
                } else {
                    orbit.advance(dt, speedNow)
                    orbit.azimuth(amountNow).toFloat()
                }
                trail.copyInto(trail, 0, 1, TRAIL_LENGTH)
                trail[TRAIL_LENGTH - 1] = azimuth
            }
        }
    }

    Surface(
        color = Color(0xFF0E1016),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        modifier = modifier
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val radius = minOf(size.width, size.height) / 2f - 14.dp.toPx()
                val center = Offset(cx, cy)

                // orbit rings
                drawCircle(Color.White.copy(alpha = 0.07f), radius, center, style = Stroke(1.dp.toPx()))
                drawCircle(Color.White.copy(alpha = 0.04f), radius * 0.62f, center, style = Stroke(1.dp.toPx()))

                // head (top view): circle, nose forward (up), ears left and right
                val headR = radius * 0.20f
                drawCircle(Color.White.copy(alpha = 0.10f), headR, center)
                drawCircle(Color.White.copy(alpha = 0.22f), headR, center, style = Stroke(1.5.dp.toPx()))
                val nose = Path().apply {
                    moveTo(cx - headR * 0.30f, cy - headR * 0.95f)
                    lineTo(cx, cy - headR * 1.38f)
                    lineTo(cx + headR * 0.30f, cy - headR * 0.95f)
                    close()
                }
                drawPath(nose, Color.White.copy(alpha = 0.22f))
                drawCircle(Color.White.copy(alpha = 0.22f), headR * 0.20f, Offset(cx - headR, cy))
                drawCircle(Color.White.copy(alpha = 0.22f), headR * 0.20f, Offset(cx + headR, cy))

                // fading trail
                val orbitR = radius * 0.82f
                for (i in 0 until TRAIL_LENGTH - 1) {
                    val a = trail[i]
                    val f = i / (TRAIL_LENGTH - 1).toFloat()
                    val p = Offset(cx + orbitR * sin(a), cy - orbitR * cos(a))
                    drawCircle(primary.copy(alpha = 0.40f * f * f), 2.dp.toPx() + 4.dp.toPx() * f, p)
                }

                // the sound: glow + core
                val a = azimuth
                val pos = Offset(cx + orbitR * sin(a), cy - orbitR * cos(a))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(primary.copy(alpha = 0.55f), Color.Transparent),
                        center = pos,
                        radius = 26.dp.toPx()
                    ),
                    radius = 26.dp.toPx(),
                    center = pos
                )
                drawCircle(primary, 6.dp.toPx(), pos)
                drawCircle(Color.White.copy(alpha = 0.85f), 2.5.dp.toPx(), pos)
            }
            Text(
                text = if (live) "LIVE" else "PREVIEW",
                style = MaterialTheme.typography.labelSmall,
                color = if (live) primary else Color(0xFF8E8E93),
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
            )
            Text(
                text = "FRONT",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.30f),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 2.dp)
            )
        }
    }
}

private const val TRAIL_LENGTH = 26

@Composable
private fun lightUi(): Boolean = MaterialTheme.colorScheme.background.luminance() > 0.5f
