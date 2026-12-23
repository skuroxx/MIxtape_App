package com.example.ui.settings

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.audio.autoeq.AutoEqIndex
import com.example.audio.autoeq.AutoEqParser
import com.example.audio.autoeq.AutoEqProfile
import com.example.audio.autoeq.AutoEqRepository
import com.example.audio.eq.BypassModes
import com.example.audio.eq.EqProfile
import com.example.player.dsp.NativeDspJni
import com.example.ui.theme.Mx
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_FILE_BYTES = 96 * 1024

/** Reads a small text file chosen by the user (at most 96 KB); null if unreadable or too large. */
internal fun readSmallTextFile(context: Context, uri: Uri): String? {
    context.contentResolver.openInputStream(uri)?.use { input ->
        val buf = ByteArray(MAX_FILE_BYTES + 1)
        var n = 0
        while (n < buf.size) {
            val r = input.read(buf, n, buf.size - n)
            if (r < 0) break
            n += r
        }
        return if (n > MAX_FILE_BYTES) null else String(buf, 0, n, Charsets.UTF_8)
    }
    return null
}

/** Text on the clipboard, or null. */
internal fun readClipboardText(context: Context): String? {
    val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.primaryClip
    return if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(context)?.toString() else null
}

/**
 * AutoEq headphone correction for ONE profile (the shared one or a single output's): search the AutoEq catalogue
 * (downloaded from the project's GitHub, so always the latest), or paste / import a ParametricEQ.txt, then dial the
 * correction strength. [edit] applies a change to whichever profile is being edited.
 */
@Composable
fun AutoEqPanel(
    profile: EqProfile,
    direct: Boolean,
    edit: ((EqProfile) -> EqProfile) -> Unit,
    /** The bypass modes that are on (empty when none); used to say which one switched this off. */
    bypass: List<BypassModes.Mode> = emptyList()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val doEdit by rememberUpdatedState(edit) // callbacks run after network waits; always act on the newest state

    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<AutoEqIndex.Entry>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var busyLabel by remember { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var graphicTab by remember { mutableStateOf(false) }
    val nativeOk = remember { NativeDspJni.available }

    val installed: AutoEqProfile? = remember(profile.autoEqProfile) {
        if (profile.autoEqProfile.isBlank()) null else AutoEqParser.parse(com.example.audio.autoeq.AutoEqTuning.strip(profile.autoEqProfile), profile.autoEqName).profile
    }

    fun applyResult(result: AutoEqParser.Result, label: String, path: String) {
        val parsed = result.profile
        if (parsed == null) {
            message = result.error ?: "Couldn't read that profile."
            return
        }
        val text = parsed.toText()
        doEdit { it.copy(autoEqEnabled = true, autoEqName = label, autoEqPath = path, autoEqProfile = text) }
        choosing = false
        query = ""
        results = emptyList()
        message = "Applied $label" + if (result.warnings.isNotEmpty()) " (${result.warnings.size} note(s) while reading it)" else ""
    }

    fun install(entry: AutoEqIndex.Entry) {
        if (busyLabel != null) return
        busyLabel = entry.label()
        message = null
        scope.launch {
            try {
                applyResult(AutoEqRepository.fetchProfile(entry), entry.label(), entry.path())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Couldn't download that profile. Check your connection."
            } finally {
                busyLabel = null
            }
        }
    }

    fun importText(text: String?) {
        if (text.isNullOrBlank()) {
            message = "There's no text to import."
            return
        }
        applyResult(AutoEqParser.parse(text, "Imported profile"), "Imported profile", "")
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) { runCatching { readSmallTextFile(context, uri) }.getOrNull() }
                if (text == null) message = "Couldn't read that file (or it is too large)." else importText(text)
            }
        }
    }

    LaunchedEffect(query) { // debounced search against the (cached) catalogue
        if (query.trim().length < 2) {
            results = emptyList()
            return@LaunchedEffect
        }
        delay(250)
        searching = true
        try {
            results = AutoEqRepository.index(context).search(query, 8)
            message = if (results.isEmpty()) "No match. Try fewer words, e.g. just the model." else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            results = emptyList()
            message = "Couldn't load the AutoEq list. Check your connection."
        } finally {
            searching = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !graphicTab, onClick = { graphicTab = false }, label = { Text("AutoEQ / PEQ") }, modifier = Modifier.weight(1f))
            FilterChip(selected = graphicTab, onClick = { graphicTab = true }, label = { Text("15-Band Graphic") }, modifier = Modifier.weight(1f))
        }
        if (graphicTab) {
            EqResponseSection(profile = profile, direct = direct, bypass = bypass)
            GraphicEqSection(profile, !direct && nativeOk, edit)
            return@Column
        }
        SettingSwitchRow(
            title = "AutoEq headphone correction",
            description = when {
                direct -> BypassModes.offWhile(bypass) ?: "Off while a bypass mode is on (your saved settings are kept)"
                !nativeOk -> "Needs the native audio engine, which isn't available in this build"
                installed != null ->
                    "${profile.autoEqName.ifBlank { "Custom profile" }} · ${installed.filters().size} filters · " +
                        "preamp ${String.format(java.util.Locale.US, "%+.1f", installed.preampDb)} dB"
                else -> "Pick your headphones below to correct them towards a neutral sound"
            },
            leadingIcon = Icons.Default.Headphones,
            checked = profile.autoEqEnabled && installed != null,
            enabled = !direct && nativeOk,
            disabledReason = if (direct) "Turn off Original quality, Bit-perfect DAC or Pure Direct in Sound & EQ first." else "The native audio engine is not available on this device.",
            onCheckedChange = { on ->
                if (installed != null) doEdit { it.copy(autoEqEnabled = on) } else message = "Choose a headphone profile first."
            }
        )

        Surface(color = Mx.slab, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Headphones, null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text(
                            if (installed == null) "No headphones selected" else profile.autoEqName.ifBlank { "Custom profile" },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            if (installed == null) "Pick a model to correct it" else "${installed.filters().size} filters",
                            style = MaterialTheme.typography.bodySmall, color = Mx.mist
                        )
                    }
                }
                Button(onClick = { choosing = !choosing }) {
                    Icon(Icons.Default.Search, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Choose headphones")
                }
            }
        }

        if (choosing) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Find your headphones") },
            placeholder = { Text("Sennheiser HD 650") },
            singleLine = true,
            trailingIcon = if (searching) {
                { CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp) }
            } else null,
            modifier = Modifier.fillMaxWidth()
        )
        }

        if (choosing) results.forEach { entry ->
            SettingRow(
                title = entry.name,
                description = entry.source +
                    (if (entry.rig.isNotEmpty()) " · ${entry.rig}" else "") +
                    (if (entry.formFactor.isNotEmpty()) " · ${entry.formFactor}" else ""),
                leadingIcon = Icons.Default.Headphones,
                enabled = busyLabel == null,
                onClick = { install(entry) },
                trailing = {
                    if (busyLabel == entry.label()) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Apply", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            )
        }

        Text("Frequency response", style = MaterialTheme.typography.titleMedium)
        EqResponseSection(profile = profile, direct = direct, bypass = bypass)

        if (installed != null) {
            SettingSliderRow(
                title = "Correction strength",
                description = "Blend between no correction (0%) and the full profile (100%). Only the filter gains are " +
                    "scaled, never their frequencies or widths, and the preamp follows so nothing clips.",
                leadingIcon = Icons.Default.Headphones,
                value = profile.autoEqStrength.toFloat(),
                valueRange = 0f..100f,
                steps = 19,
                valueLabel = { "${it.toInt()}%" },
                onValueChangeFinished = { v -> doEdit { it.copy(autoEqStrength = v.toInt().coerceIn(0, 100)) } },
                enabled = !direct,
                disabledReason = "Turn off Original quality, Bit-perfect DAC or Pure Direct in Sound & EQ first."
            )
        }

        if (installed != null) AutoEqTuningSection(profile, installed, !direct && nativeOk, edit)

        SettingRow(
            title = "Paste a profile",
            description = "Copy a ParametricEQ.txt (from autoeq.app or another equalizer), then tap here",
            leadingIcon = Icons.Default.ContentPaste,
            onClick = { importText(readClipboardText(context)) }
        )
        SettingRow(
            title = "Import a profile file",
            description = "Choose a ParametricEQ.txt from this device",
            leadingIcon = Icons.Default.FolderOpen,
            onClick = { filePicker.launch(arrayOf("text/*", "application/octet-stream")) }
        )
        if (installed != null) {
            SettingRow(
                title = "Remove profile",
                description = profile.autoEqName.ifBlank { "Custom profile" },
                leadingIcon = Icons.Default.Delete,
                onClick = {
                    doEdit { it.copy(autoEqEnabled = false, autoEqName = "", autoEqPath = "", autoEqProfile = "") }
                    message = "Profile removed"
                }
            )
        }

        message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = Mx.mist, modifier = Modifier.padding(horizontal = 8.dp))
        }
        Text(
            "Profiles from the AutoEq project (github.com/jaakkopasanen/AutoEq, MIT licence); measurements by oratory1990, " +
                "crinacle, Rtings and others. A profile is downloaded only when you pick it.",
            style = MaterialTheme.typography.bodySmall,
            color = Mx.mist,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
    }
}
