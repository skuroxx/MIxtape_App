package com.example.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.audio.autoeq.AutoEqFilter
import com.example.audio.autoeq.AutoEqParser
import com.example.audio.autoeq.AutoEqProfile
import com.example.audio.eq.EqProfile
import com.example.player.dsp.EqPipeline
import com.example.ui.theme.Mx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

private val TYPE_CHOICES = listOf(
    AutoEqFilter.Type.PEAKING to "Peak",
    AutoEqFilter.Type.LOW_SHELF to "Low shelf",
    AutoEqFilter.Type.HIGH_SHELF to "High shelf"
)

private fun formatHz(hz: Double): String = if (hz >= 1000.0) String.format(java.util.Locale.US, "%.2f kHz", hz / 1000.0) else "${hz.roundToInt()} Hz"

/** Three significant digits, so a slider position becomes a clean number like 1230 Hz. */
private fun roundFrequency(hz: Double): Float {
    val magnitude = 10.0.pow(kotlin.math.floor(log10(hz)) - 2)
    return ((hz / magnitude).roundToInt() * magnitude).toFloat().coerceIn(20f, 20000f)
}

/**
 * The user's own parametric EQ for one profile: any number of bands (up to 16) with a filter type, frequency, gain and
 * Q each, an overall preamp, and import / export in the same ParametricEQ.txt format AutoEq and Equalizer APO use.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomEqEditor(
    profile: EqProfile,
    direct: Boolean,
    appliedEqText: () -> String,
    edit: ((EqProfile) -> EqProfile) -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val doEdit by rememberUpdatedState(edit)

    val parsed: AutoEqProfile? = remember(profile.customEq) {
        if (profile.customEq.isBlank()) null else AutoEqParser.parse(profile.customEq, "Custom").profile
    }
    val bands: List<AutoEqFilter> = parsed?.filters() ?: emptyList()
    val preamp: Float = parsed?.preampDb ?: 0f

    fun save(newBands: List<AutoEqFilter>, newPreamp: Float, enable: Boolean = false) {
        val text = if (newBands.isEmpty()) "" else AutoEqProfile("Custom", newPreamp, false, newBands).toText()
        doEdit { it.copy(customEq = text, customEnabled = if (newBands.isEmpty()) false else it.customEnabled || enable) }
    }

    fun importText(text: String?) {
        val result = AutoEqParser.parse(text, "Custom")
        val p = result.profile
        if (p == null) {
            onMessage(result.error ?: "Couldn't read that text.")
            return
        }
        val toStore = p.toText()
        doEdit { it.copy(customEq = toStore, customEnabled = true) }
        onMessage("Imported ${p.filters().size} band(s)" + if (result.warnings.isNotEmpty()) " (${result.warnings.size} note(s))" else "")
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) { runCatching { readSmallTextFile(context, uri) }.getOrNull() }
                if (text == null) onMessage("Couldn't read that file (or it is too large).") else importText(text)
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingSwitchRow(
            title = "Custom parametric EQ",
            description = if (bands.isEmpty()) "Add bands below, or import a ParametricEQ.txt"
            else "${bands.size} band(s) applied after the AutoEq correction and before the preset curve",
            leadingIcon = Icons.Default.Tune,
            checked = profile.customEnabled && bands.isNotEmpty(),
            enabled = !direct && bands.isNotEmpty(),
            disabledReason = if (direct) "Turn off Original quality, Bit-perfect DAC or Pure Direct in Sound & EQ first." else "Add at least one band first.",
            onCheckedChange = { on -> doEdit { it.copy(customEnabled = on) } }
        )

        if (bands.isNotEmpty()) {
            SettingSliderRow(
                title = "Custom EQ preamp",
                description = "Lower this if your boosts make the sound distort",
                leadingIcon = Icons.Default.Tune,
                value = preamp.coerceIn(-12f, 6f),
                valueRange = -12f..6f,
                steps = 35,
                valueLabel = { String.format(java.util.Locale.US, "%+.1f dB", it) },
                onValueChangeFinished = { v -> save(bands, (v * 2f).roundToInt() / 2f) },
                enabled = !direct,
                disabledReason = "Turn off Original quality, Bit-perfect DAC or Pure Direct in Sound & EQ first."
            )
        }

        bands.forEachIndexed { index, band ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    Text("Band ${index + 1}", style = MaterialTheme.typography.titleSmall, color = Mx.ink, modifier = Modifier.weight(1f))
                    IconButton(onClick = { save(bands.filterIndexed { i, _ -> i != index }, preamp) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete band ${index + 1}", tint = Mx.mist)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 8.dp)) {
                    TYPE_CHOICES.forEach { (type, label) ->
                        FilterChip(
                            selected = band.type == type,
                            onClick = {
                                save(bands.mapIndexed { i, b -> if (i == index) AutoEqFilter(type, b.freqHz, b.gainDb, b.q) else b }, preamp)
                            },
                            label = { Text(label) }
                        )
                    }
                }
                SettingSliderRow(
                    title = "Frequency",
                    value = log10(band.freqHz.toDouble()).toFloat().coerceIn(log10(20.0).toFloat(), log10(20000.0).toFloat()),
                    valueRange = log10(20.0).toFloat()..log10(20000.0).toFloat(),
                    valueLabel = { formatHz(10.0.pow(it.toDouble())) },
                    onValueChangeFinished = { v ->
                        val f = roundFrequency(10.0.pow(v.toDouble()))
                        save(bands.mapIndexed { i, b -> if (i == index) AutoEqFilter(b.type, f, b.gainDb, b.q) else b }, preamp)
                    },
                enabled = !direct,
                disabledReason = "Turn off Original quality, Bit-perfect DAC or Pure Direct in Sound & EQ first."
            )
                SettingSliderRow(
                    title = "Gain",
                    value = band.gainDb.coerceIn(-15f, 15f),
                    valueRange = -15f..15f,
                    valueLabel = { String.format(java.util.Locale.US, "%+.1f dB", it) },
                    onValueChangeFinished = { v ->
                        val g = (v * 10f).roundToInt() / 10f
                        save(bands.mapIndexed { i, b -> if (i == index) AutoEqFilter(b.type, b.freqHz, g, b.q) else b }, preamp)
                    },
                enabled = !direct,
                disabledReason = "Turn off Original quality, Bit-perfect DAC or Pure Direct in Sound & EQ first."
            )
                SettingSliderRow(
                    title = "Q (width)",
                    description = "Higher = narrower",
                    value = band.q.coerceIn(0.2f, 10f),
                    valueRange = 0.2f..10f,
                    valueLabel = { String.format(java.util.Locale.US, "%.2f", it) },
                    onValueChangeFinished = { v ->
                        val q = (v * 100f).roundToInt() / 100f
                        save(bands.mapIndexed { i, b -> if (i == index) AutoEqFilter(b.type, b.freqHz, b.gainDb, q) else b }, preamp)
                    },
                enabled = !direct,
                disabledReason = "Turn off Original quality, Bit-perfect DAC or Pure Direct in Sound & EQ first."
            )
            }
        }

        SettingRow(
            title = "Add a band",
            description = if (bands.size >= AutoEqProfile.MAX_FILTERS) "Up to ${AutoEqProfile.MAX_FILTERS} bands" else "A peak at the next free octave; set its gain to hear it",
            leadingIcon = Icons.Default.Add,
            enabled = bands.size < AutoEqProfile.MAX_FILTERS,
            onClick = {
                val free = EqPipeline.PRESET_CENTERS_HZ.firstOrNull { c -> bands.none { it.freqHz == c } } ?: 1000f
                save(bands + AutoEqFilter(AutoEqFilter.Type.PEAKING, free, 3f, 1.0f), preamp, enable = true)
            }
        )

        if (bands.isNotEmpty()) {
            SettingRow(
                title = "Copy custom EQ",
                description = "Puts it on the clipboard as ParametricEQ.txt text",
                leadingIcon = Icons.Default.ContentCopy,
                onClick = {
                    copyText(context, "Mixtape custom EQ", profile.customEq)
                    onMessage("Custom EQ copied")
                }
            )
            SettingRow(
                title = "Share custom EQ",
                description = "Send it to another app or person",
                leadingIcon = Icons.Default.Share,
                onClick = { shareText(context, profile.customEq) }
            )
        }
        SettingRow(
            title = "Paste custom EQ",
            description = "Replace the bands with a ParametricEQ.txt from the clipboard",
            leadingIcon = Icons.Default.ContentPaste,
            onClick = { importText(readClipboardText(context)) }
        )
        SettingRow(
            title = "Import custom EQ from a file",
            description = "Choose a ParametricEQ.txt from this device",
            leadingIcon = Icons.Default.FolderOpen,
            onClick = { filePicker.launch(arrayOf("text/*", "application/octet-stream")) }
        )
        SettingRow(
            title = "Copy the applied EQ",
            description = "Everything combined (AutoEq at its strength + custom bands + preset) in one ParametricEQ.txt, for use in other apps",
            leadingIcon = Icons.Default.ContentCopy,
            onClick = {
                copyText(context, "Mixtape applied EQ", appliedEqText())
                onMessage("Applied EQ copied")
            }
        )
    }
}

private fun copyText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun shareText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Mixtape EQ")
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, "Share EQ").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
