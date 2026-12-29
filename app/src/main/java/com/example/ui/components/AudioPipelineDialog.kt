package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.LocalMusic
import com.example.data.model.PlaybackState
import com.example.data.model.TrackItem
import com.example.player.PIPELINE_UNKNOWN
import com.example.player.AudioPipelineInput
import com.example.player.GainOwnership
import com.example.player.PipelineSection
import com.example.player.PlaybackDiagnostics
import com.example.player.SoundEngine
import com.example.player.buildAudioPipeline
import com.example.player.dsp.DspDiagnostics
import com.example.player.dsp.OutputRouter
import com.example.player.usb.UsbDirectConfig
import kotlinx.coroutines.delay

/**
 * "Audio Pipeline: live signal path, decoder to output". Opened by tapping the bitrate line under the seek bar in
 * Now Playing. Read only: it never touches the player, the DSP or any setting, it only reads the same live
 * diagnostics the Settings audio panel reads, once a second while it is open. Facts the app does not record show a dash.
 */
@Composable
fun AudioPipelineDialog(
    track: TrackItem,
    playbackState: PlaybackState,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { OutputRouter.start(context) }
    val route by OutputRouter.route.collectAsState()
    val bitPerfect by SoundEngine.bitPerfectStatus.collectAsState()

    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            tick++
        }
    }

    val badge = playbackState.activeFormatBadge
    val bitrate = playbackState.audioBitrateKbps
    val rate = playbackState.audioSampleRateHz
    val sections = remember(tick, track.videoId, badge, bitrate, rate, route, bitPerfect) {
        val format = DspDiagnostics.format
        val published = DspDiagnostics.published
        val stats = DspDiagnostics.nativeStats()
        val gain = GainOwnership.last
        val usbDirect = UsbDirectConfig.streaming
        buildAudioPipeline(
            AudioPipelineInput(
                isLocal = LocalMusic.isLocal(track.videoId),
                sourceName = com.example.player.PlaybackDiagnostics.streamSources[track.videoId] ?: PIPELINE_UNKNOWN,
                toneStages = buildList {
                    val config = SoundEngine.config.value
                    if (config.studioClarity) add("Studio Clarity")
                    if (config.bassPunch != com.example.audio.eq.BassPunch.OFF) add("Bass Punch")
                },
                stereoStages = buildList {
                    val extras = com.example.player.PlaybackExtras.values
                    if (!SoundEngine.config.value.direct) {
                        if (extras.mono) add("Mono") else if (extras.crossfeed) add("Crossfeed")
                        if (extras.balance != 0f) add("Balance")
                    }
                },
                badge = badge,
                bitrateKbps = bitrate,
                streamRateHz = rate,
                channels = format?.channels ?: 0,
                decodedEncoding = SoundEngine.streamPcm.value?.encoding ?: 0,
                dspRateHz = format?.sampleRate ?: 0,
                bypass = published?.bypass,
                bypassReason = published?.bypassReason,
                filterCount = published?.filterCount ?: 0,
                autoEqName = published?.autoEqName,
                customBands = published?.customBands ?: 0,
                gainDb = gain?.let { it.normalizationDb + it.preampDb },
                headroomTrimDb = published?.headroomTrimDb,
                limiterReductionDb = if (stats.mixPermille > 0L) stats.limiterReductionDb.toFloat() else null,
                usbDirect = usbDirect,
                bitPerfectEngaged = bitPerfect.isEngaged(),
                outputRateHz = if (usbDirect) UsbDirectConfig.streamRate else PlaybackDiagnostics.audioTrackSampleRate,
                trackEncoding = PlaybackDiagnostics.audioTrackEncoding,
                trackRateHz = PlaybackDiagnostics.audioTrackSampleRate,
                routeLabel = route.kind.label,
                deviceName = route.activeDeviceName,
                atmosLabel = com.example.player.atmos.AtmosPlaybackEngine.pipelineLabel()
            ).let { input ->
                val mode = com.example.player.aaudio.AAudioConfig.activeMode
                // AAudio takes the samples before any of the app's processing
                if (mode == null) input
                else input.copy(
                    aaudioMode = mode, outputRateHz = 0, bypass = true, toneStages = emptyList(), stereoStages = emptyList(),
                    limiterReductionDb = null
                )
            }
        )
    }

    // solid theme colours, forced opaque so nothing behind the dialog shows through
    val scheme = MaterialTheme.colorScheme
    val panel = scheme.surface.copy(alpha = 1f)
    val card = scheme.surfaceVariant.copy(alpha = 1f)
    val ink = scheme.onSurface
    val mist = scheme.onSurfaceVariant

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            color = panel,
            contentColor = ink,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("audio_pipeline_dialog")
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    "Audio pipeline",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = ink,
                    modifier = Modifier.padding(start = 4.dp, bottom = 12.dp)
                )
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    sections.forEach { section -> PipelineSectionBlock(section, card, ink, mist) }
                }
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(48.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("Done", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun PipelineSectionBlock(section: PipelineSection, card: Color, ink: Color, mist: Color) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(card, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(sectionIcon(section.kind), contentDescription = null, tint = mist, modifier = Modifier.size(18.dp))
            Text(
                section.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = ink,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
        section.rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(row.label, style = MaterialTheme.typography.bodyMedium, color = mist, modifier = Modifier.weight(0.4f))
                Text(
                    row.value,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = ink,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(0.6f)
                )
            }
        }
    }
}

private fun sectionIcon(kind: PipelineSection.Kind): ImageVector = when (kind) {
    PipelineSection.Kind.TRACK -> Icons.Default.HighQuality
    PipelineSection.Kind.DECODER -> Icons.Default.Speed
    PipelineSection.Kind.RESAMPLER -> Icons.Default.Equalizer
    PipelineSection.Kind.DSP -> Icons.Default.GraphicEq
    PipelineSection.Kind.OUTPUT -> Icons.Default.Headphones
}
