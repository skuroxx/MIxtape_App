package com.example.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.audio.eq.BypassModes
import com.example.audio.eq.OutputFormatStatus
import com.example.audio.eq.OutputKind
import com.example.audio.eq.RouteDecision
import com.example.data.model.UserSettings
import com.example.player.PlaybackDiagnostics
import com.example.player.PlaybackTuning
import com.example.player.dsp.DspDiagnostics
import com.example.player.dsp.NativeDspJni
import com.example.player.dsp.OutputRouter
import com.example.ui.theme.Mx
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * The four separate facts about 32-bit output: what was requested, whether Original quality forces it, what the running
 * player was started with, and the format of the audio track that is really playing. It only says "active" when that
 * last one is 32-bit float, never because a setting is true. Refreshes once a second.
 */
@Composable
fun OutputFormatStatusCard(requested: Boolean, originalQuality: Boolean) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            tick++
        }
    }
    val status = remember(requested, originalQuality, tick) {
        OutputFormatStatus.of(requested, originalQuality, PlaybackTuning.activeFloatOutput, PlaybackDiagnostics.audioTrackEncoding)
    }
    Surface(color = Mx.slab, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                status.headline(),
                style = MaterialTheme.typography.titleSmall,
                color = if (status.restartNeeded) MaterialTheme.colorScheme.error else Mx.ink
            )
            Text(status.requestedLine(), style = MaterialTheme.typography.bodySmall, color = Mx.mist)
            Text(status.forcedLine(), style = MaterialTheme.typography.bodySmall, color = Mx.mist)
            Text(status.playerLine(), style = MaterialTheme.typography.bodySmall, color = Mx.mist)
            Text(status.actualLine(), style = MaterialTheme.typography.bodySmall, color = Mx.mist)
        }
    }
}

/**
 * Live audio facts for debugging: the bypass modes in force, every connected output and which one is active (and
 * whether Android chose it or Mixtape inferred it), which EQ profile is in use and where it came from, the stream
 * format, DSP state, 32-bit output status and counters. Refreshes once a second while visible.
 */
@Composable
fun AudioDiagnosticsPanel(settings: UserSettings) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { OutputRouter.start(context) }
    val route by OutputRouter.route.collectAsState()
    val bitPerfect by com.example.player.SoundEngine.bitPerfectStatus.collectAsState()
    val mixer by com.example.player.SoundEngine.bitPerfectMixer.collectAsState()
    val directStatus by com.example.player.usb.UsbDirectConfig.status.collectAsState()
    val fallbackCapped by com.example.player.SoundEngine.fallbackGainCapped.collectAsState()

    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            tick++
        }
    }
    val engineLoaded = remember { NativeDspJni.available }
    val stats = remember(tick) { DspDiagnostics.nativeStats() }
    val published = remember(tick) { DspDiagnostics.published }
    val format = remember(tick) { DspDiagnostics.format }
    val playback = remember(tick) { PlaybackDiagnostics.snapshot() }
    val nativeFailures = remember(tick) { DspDiagnostics.nativeFailures.get() }
    val configureFailures = remember(tick) { DspDiagnostics.configureFailures.get() }
    val scratchCopies = remember(tick) { DspDiagnostics.scratchCopies.get() }

    val modes = BypassModes.active(settings.soundOriginalQuality, settings.bitPerfectDac, settings.soundPureDirect)

    val state = when {
        !engineLoaded -> "Unavailable: the native audio engine could not be loaded"
        format == null -> "Idle: no stream the engine handles yet (play a song)"
        published?.bypass == true -> "Bypassed by ${published.bypassReason ?: "a bypass mode"}: samples are copied untouched"
        stats.mixPermille in 1L..999L -> "Switching: cross-fading ${stats.mixPermille / 10}%"
        stats.mixPermille >= 1000 -> "Processing"
        else -> "Bypass: no EQ or gain is active, samples are copied untouched"
    }
    val problems = playback.underruns.toLong() + playback.audioErrors + nativeFailures + configureFailures

    val connectedText = route.connected
        .joinToString("; ") { "${it.name} (${it.kind?.label ?: "other output"})" }
        .ifEmpty { "None reported" }
    val howChosen = when (route.source) {
        RouteDecision.Source.ANDROID_SELECTED -> "Selected by Android: this is the route Android reports media is using."
        RouteDecision.Source.INFERRED ->
            "Inferred by Mixtape, not confirmed by Android: " +
                (if (route.androidVersionReportsRoute) "Android did not report a usable route" else "this Android version cannot report the active route") +
                ", so the connected outputs were ranked USB > wired > Bluetooth > speaker."
        RouteDecision.Source.ASSUMED -> "Assumed: no usable output was reported, so the phone speaker is assumed."
    }
    val manualOutput = OutputKind.fromKey(settings.eqManualOutput)
    val selectionText = if (settings.eqAutoSwitch) "Automatic: the profile follows the active output"
    else "Manual: always using the ${manualOutput.label} profile" +
        if (manualOutput != route.kind) ", even though the active output is ${route.kind.label}" else ""

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingRow(
            title = "Bypass modes",
            description = if (modes.isEmpty()) "None: nothing is bypassed"
            else modes.joinToString("\n") { "${it.label}: ${BypassModes.explain(it)}" },
            leadingIcon = Icons.Default.HighQuality
        )
        SettingRow(
            title = "Connected outputs",
            description = connectedText,
            leadingIcon = Icons.Default.Headphones
        )
        SettingRow(
            title = "Active output",
            description = route.kind.label + (route.activeDeviceName?.let { " · $it" } ?: ""),
            leadingIcon = Icons.Default.Headphones
        )
        SettingRow(
            title = "How the active output was chosen",
            description = howChosen + if (route.stale) "\nLast read failed: this may be out of date, it will refresh on the next device change or when playback starts." else "",
            leadingIcon = Icons.Default.Headphones
        )
        SettingRow(
            title = "Signal path",
            description = if (com.example.player.usb.UsbDirectConfig.streaming) {
                com.example.audio.eq.SignalPath.direct(
                    com.example.player.usb.UsbDirectConfig.streamRate,
                    com.example.player.usb.UsbDirectConfig.streamEncoding, directStatus
                )
            } else com.example.audio.eq.SignalPath.describe(
                format?.sampleRate ?: 0, com.example.player.SoundEngine.streamPcm.value?.encoding ?: 0,
                published?.bypass == true || modes.isNotEmpty(), bitPerfect,
                mixer?.sampleRate ?: 0, mixer?.encoding ?: 0, route.activeDeviceName
            ),
            leadingIcon = Icons.Default.GraphicEq
        )
        run {
            val gain = remember(tick) { com.example.player.GainOwnership.last }
            val front = remember(tick) { com.example.player.SoundEngine.frontPcmActive.value }
            val fin = remember(tick) { com.example.player.SoundEngine.finalPcmActive.value }
            SettingRow(
                title = "Gain ownership",
                description = "Native FRONT stage: ${if (front) "active" else "inactive"} · native FINAL (limiter): ${if (fin) "active" else "inactive"}\n" +
                    (gain?.describe() ?: "No gain calculated yet (play a song)") +
                    String.format(Locale.US, "\nLimiter gain reduction now %.1f dB (recent peak %.1f dB)", stats.limiterReductionDb, stats.limiterReductionHoldDb) +
                    "\nValues are what Mixtape requested and calculated; crossfade, USB system gain and OEM processing are not included.",
                leadingIcon = Icons.Default.GraphicEq
            )
        }
        SettingRow(
            title = "Direct USB output",
            description = directStatus,
            leadingIcon = Icons.Default.GraphicEq
        )
        SettingRow(
            title = "Bit-perfect USB",
            description = bitPerfect.message,
            leadingIcon = Icons.Default.HighQuality
        )
        if (published?.limiterMissing == true || fallbackCapped) {
            SettingRow(
                title = "Limiter safety",
                description = (if (published?.limiterMissing == true)
                    "The final limiter is not running for a stream: boosts are held at 0 dB until it is back. " else "") +
                    (if (fallbackCapped) "The platform-effects fallback is active: positive gain is capped at +" +
                        "${com.example.audio.eq.FallbackGain.MAX_UNPROTECTED_GAIN_DB.toInt()} dB because it has no limiter. " else ""),
                leadingIcon = Icons.Default.Warning
            )
        }
        SettingRow(title = "Profile selection", description = selectionText, leadingIcon = Icons.Default.Equalizer)
        SettingRow(
            title = "Active EQ profile",
            description = published?.let { "${it.kind.label} profile, from ${it.profileSource.label}" } ?: "Starts with the first song",
            leadingIcon = Icons.Default.Equalizer
        )
        SettingRow(
            title = "Stream format",
            description = format?.let {
                String.format(Locale.US, "%.1f kHz · %d channel%s · %s", it.sampleRate / 1000.0, it.channels, if (it.channels == 1) "" else "s", it.encoding)
            } ?: "No stream yet",
            leadingIcon = Icons.Default.GraphicEq
        )
        SettingRow(title = "DSP state", description = state, leadingIcon = Icons.Default.Speed)
        SettingRow(
            title = "Limiter",
            description = if (stats.mixPermille <= 0L) "Idle: nothing is being processed"
            else String.format(
                Locale.US, "Gain reduction %.1f dB now, up to %.1f dB over the last second or two · look-ahead %.1f ms",
                stats.limiterReductionDb, stats.limiterReductionHoldDb,
                if (format != null && format.sampleRate > 0) stats.latencyFrames * 1000.0 / format.sampleRate else 0.0
            ),
            leadingIcon = Icons.Default.Speed
        )
        SettingRow(
            title = "AutoEq",
            description = published?.let { p -> p.autoEqName?.let { "$it · ${p.autoEqStrengthPct}% strength" } } ?: "Not applied",
            leadingIcon = Icons.Default.Headphones
        )
        SettingRow(
            title = "Applied EQ",
            description = published?.let {
                if (it.bypass) "Nothing (bypassed by ${it.bypassReason ?: "a bypass mode"})"
                else "${it.filterCount} filter(s) sent to the engine (${stats.activeFilters} active at this sample rate) · " +
                    String.format(Locale.US, "gain %+.1f dB", it.gainDb) +
                    (if (it.headroomTrimDb < -0.05f) String.format(Locale.US, " (includes %.1f dB automatic headroom)", it.headroomTrimDb) else "") +
                    (if (it.customBands > 0) " · ${it.customBands} custom band(s)" else "")
            } ?: "Nothing yet",
            leadingIcon = Icons.Default.Equalizer
        )
        SettingRow(
            title = "Audio processed",
            description = "${compact(stats.framesIn)} frames in · ${compact(stats.framesProcessed)} processed · " +
                "${compact(stats.framesBypassed)} copied untouched · ${stats.paramUpdates} setting change(s)",
            leadingIcon = Icons.Default.Speed
        )
        OutputFormatStatusCard(requested = settings.soundHiResOutput, originalQuality = settings.soundOriginalQuality)
        SettingRow(
            title = "Problems",
            description = "Underruns ${playback.underruns} · Audio errors ${playback.audioErrors} · " +
                "DSP buffers refused $nativeFailures · DSP setup failures $configureFailures" +
                (if (stats.paramContention > 0) " · setting reads retried ${stats.paramContention}" else "") +
                (if (scratchCopies > 0) " · buffers copied $scratchCopies" else "") +
                if (problems == 0L) " · all clear" else "",
            leadingIcon = Icons.Default.Warning
        )
        SettingRow(
            title = "Reset counters",
            description = "Sets the underrun, error and DSP counters back to zero",
            leadingIcon = Icons.Default.Refresh,
            onClick = {
                DspDiagnostics.reset()
                PlaybackDiagnostics.reset()
                tick++
            }
        )
    }
}

private fun compact(n: Long): String = when {
    n >= 1_000_000_000L -> String.format(Locale.US, "%.1fG", n / 1e9)
    n >= 1_000_000L -> String.format(Locale.US, "%.1fM", n / 1e6)
    n >= 10_000L -> String.format(Locale.US, "%.1fk", n / 1e3)
    else -> n.toString()
}
