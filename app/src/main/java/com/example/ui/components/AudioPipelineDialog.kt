package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.LocalMusic
import com.example.data.model.PlaybackState
import com.example.data.model.TrackItem
import com.example.player.AudioPipelineInput
import com.example.player.GainOwnership
import com.example.player.PipelineSection
import com.example.player.PlaybackDiagnostics
import com.example.player.SoundEngine
import com.example.player.buildAudioPipeline
import com.example.player.dsp.DspDiagnostics
import com.example.player.dsp.OutputRouter
import com.example.player.usb.UsbDirectConfig
import com.example.ui.theme.Mx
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
                limiterReductionDb = if (stats.mixPermille > 0L) stats.limiterReductionDb.toFloat() else null,
                usbDirect = usbDirect,
                bitPerfectEngaged = bitPerfect.isEngaged(),
                outputRateHz = if (usbDirect) UsbDirectConfig.streamRate else PlaybackDiagnostics.audioTrackSampleRate,
                trackEncoding = PlaybackDiagnostics.audioTrackEncoding,
                trackRateHz = PlaybackDiagnostics.audioTrackSampleRate,
                routeLabel = route.kind.label,
                deviceName = route.activeDeviceName,
                atmosLabel = com.example.player.atmos.AtmosPlaybackEngine.pipelineLabel()
            )
        )
    }

    val ink = Mx.ink
    val mist = Mx.mist
    val line = Mx.hairline

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            color = Mx.slab,
            contentColor = ink,
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .testTag("audio_pipeline_dialog")
        ) {
            Column(modifier = Modifier.padding(top = 20.dp)) {
                Text(
                    "Audio Pipeline",
                    style = MaterialTheme.typography.titleLarge,
                    color = ink,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                )
                Text(
                    "Live signal path, decoder to output",
                    style = MaterialTheme.typography.bodyMedium,
                    color = mist,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)
                )
                Column(
                    modifier = Modifier
                        .heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 12.dp)
                        // the vertical rail the section icons sit on
                        .drawBehind {
                            val x = 16.dp.toPx()
                            drawLine(line, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.5.dp.toPx())
                        }
                ) {
                    sections.forEachIndexed { index, section ->
                        if (index > 0) {
                            Box(Modifier.fillMaxWidth().padding(start = 44.dp, top = 12.dp, bottom = 12.dp).height(1.dp).background(line))
                        }
                        PipelineSectionBlock(section, ink, mist)
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(line))
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text("Done", style = MaterialTheme.typography.titleMedium, color = ink)
                }
            }
        }
    }
}

@Composable
private fun PipelineSectionBlock(section: PipelineSection, ink: androidx.compose.ui.graphics.Color, mist: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier.size(32.dp).background(Mx.slab, CircleShape).border(1.dp, Mx.hairline, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(sectionIcon(section.kind), contentDescription = null, tint = mist, modifier = Modifier.size(18.dp))
        }
        Column(modifier = Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(section.title, style = MaterialTheme.typography.labelLarge, color = mist)
            section.rows.forEach { row ->
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(row.label + ": ") }
                        append(row.value)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = ink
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
