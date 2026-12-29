package com.example.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.audio.autoeq.*
import com.example.audio.eq.EqProfile
import com.example.ui.theme.Mx
import java.util.Locale

private val TARGETS = listOf(
    "Lab target (AutoEQ default)" to AutoEqTuning(),
    "Warmer" to AutoEqTuning(2f, -0.4f),
    "Brighter" to AutoEqTuning(0f, 0.4f),
    "Bass boost" to AutoEqTuning(5f, 0f),
    "Less bass" to AutoEqTuning(-3f, 0f)
)

@Composable
private fun LevelSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, unit: String, enabled: Boolean, onDone: (Float) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value) }
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(String.format(Locale.US, "%+.1f %s", v, unit), style = MaterialTheme.typography.labelLarge)
        }
        Slider(
            value = v.coerceIn(range.start, range.endInclusive), valueRange = range, enabled = enabled,
            onValueChange = { v = Math.round(it * 10f) / 10f }, onValueChangeFinished = { onDone(v) }
        )
    }
}

/** Target dropdown, Bass and Tilt sliders, and the list of filters being applied. */
@Composable
internal fun AutoEqTuningSection(profile: EqProfile, base: AutoEqProfile, enabled: Boolean, edit: ((EqProfile) -> EqProfile) -> Unit) {
    val tuning = AutoEqTuning.read(profile.autoEqProfile)
    fun save(t: AutoEqTuning) = edit { it.copy(autoEqProfile = t.writeInto(it.autoEqProfile)) }
    val custom = "Custom"
    SettingDropdownRow(
        title = "Target",
        description = "Bass and tilt adjustments on top of the lab's target",
        leadingIcon = Icons.Default.Tune,
        options = TARGETS.map { it.first },
        selected = TARGETS.firstOrNull { it.second == tuning }?.first ?: custom,
        optionLabel = { it },
        onSelect = { name -> TARGETS.firstOrNull { it.first == name }?.let { save(it.second) } },
        enabled = enabled,
        disabledReason = "Turn off the bypass mode first."
    )
    LevelSlider("Bass", tuning.bassDb, -6f..8f, "dB", enabled) { save(tuning.copy(bassDb = it)) }
    LevelSlider("Tilt", tuning.tilt, -1f..1f, "dB/oct", enabled) { save(tuning.copy(tilt = it)) }

    Text("Parametric EQ", style = MaterialTheme.typography.titleMedium)
    Surface(color = Mx.slab, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tuning.applyTo(base).withStrength(profile.autoEqStrength / 100f, 48000).filters().forEachIndexed { i, f ->
                Text(
                    String.format(Locale.US, "%d.  %s   %.0f Hz   %+.1f dB   Q %.2f", i + 1, f.type.token, f.freqHz, f.gainDb, f.q),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
