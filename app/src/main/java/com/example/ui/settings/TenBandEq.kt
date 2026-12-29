package com.example.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.autoeq.AutoEqFilter
import com.example.audio.autoeq.AutoEqParser
import com.example.audio.autoeq.AutoEqProfile
import com.example.audio.eq.EqProfile
import kotlin.math.roundToInt

private val BANDS = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
private const val RANGE_DB = 12f

/** Ten vertical sliders, one per octave, stored as the profile's custom bands. */
@Composable
internal fun TenBandEq(profile: EqProfile, enabled: Boolean, edit: ((EqProfile) -> EqProfile) -> Unit) {
    val current = remember(profile.customEq) {
        if (profile.customEq.isBlank()) emptyList() else AutoEqParser.parse(profile.customEq, "Custom").profile?.filters().orEmpty()
    }
    val isTenBand = current.size == BANDS.size && current.indices.all { current[it].freqHz == BANDS[it] }
    var gains by remember(profile.customEq) {
        mutableStateOf(List(BANDS.size) { if (isTenBand) current[it].gainDb else 0f })
    }

    fun save(values: List<Float>) {
        val filters = BANDS.indices.map { AutoEqFilter(AutoEqFilter.Type.PEAKING, BANDS[it], values[it], 1.41f) }
        // turned down by the largest boost, so raising a band cannot clip
        val preamp = -AutoEqProfile.peakGainDb(filters, 48000).coerceAtLeast(0f)
        edit { it.copy(customEnabled = true, customEq = AutoEqProfile("Custom", preamp, false, filters).toText()) }
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 12.dp)) {
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("10-band EQ", style = MaterialTheme.typography.titleMedium)
                    Text("Added on top of the EQ preset", style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = profile.customEnabled,
                    onCheckedChange = { on -> edit { it.copy(customEnabled = on) } },
                    enabled = enabled
                )
            }
            if (current.isNotEmpty() && !isTenBand) {
                Text(
                    "Moving a slider replaces your other custom bands.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(8.dp)
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                BANDS.forEachIndexed { i, hz ->
                    val label = if (hz >= 1000f) "${(hz / 1000f).roundToInt()}k" else "${hz.roundToInt()}"
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("%+d".format(gains[i].roundToInt()), fontSize = 11.sp, maxLines = 1)
                        VerticalBand(
                            value = gains[i],
                            enabled = enabled,
                            label = "$label hertz",
                            onChange = { v -> gains = gains.toMutableList().also { it[i] = v } },
                            onDone = { save(gains) }
                        )
                        Text(label, fontSize = 11.sp, maxLines = 1, textAlign = TextAlign.Center)
                    }
                }
            }
            TextButton(
                onClick = { save(List(BANDS.size) { 0f }) },
                enabled = enabled,
                modifier = Modifier.align(Alignment.End)
            ) { Text("Reset to flat") }
        }
    }
}

@Composable
private fun VerticalBand(value: Float, enabled: Boolean, label: String, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val active = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val track = MaterialTheme.colorScheme.surfaceContainerLowest

    // top of the slider is +12 dB, snapped to half steps
    fun dbAt(y: Float, height: Int): Float =
        (((0.5f - y / height) * 2f * RANGE_DB).coerceIn(-RANGE_DB, RANGE_DB) * 2f).roundToInt() / 2f

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(180.dp)
            .padding(vertical = 8.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value, -RANGE_DB..RANGE_DB)
                setProgress { target ->
                    if (enabled) { change(target.coerceIn(-RANGE_DB, RANGE_DB)); done() }
                    enabled
                }
            }
            .pointerInput(enabled) {
                if (enabled) detectVerticalDragGestures(
                    onDragStart = { change(dbAt(it.y, size.height)) },
                    onDragEnd = { done() },
                    onDragCancel = { done() }
                ) { pointer, _ -> pointer.consume(); change(dbAt(pointer.position.y, size.height)) }
            }
            .pointerInput(enabled) {
                if (enabled) detectTapGestures { change(dbAt(it.y, size.height)); done() }
            }
    ) {
        val x = size.width / 2f
        val y = size.height * (0.5f - value / (2f * RANGE_DB))
        val width = 6.dp.toPx()
        drawLine(track, Offset(x, 0f), Offset(x, size.height), width, StrokeCap.Round)
        drawLine(active, Offset(x, size.height / 2f), Offset(x, y), width, StrokeCap.Round)
        drawCircle(active, 8.dp.toPx(), Offset(x, y))
    }
}
