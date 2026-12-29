package com.example.ui.settings

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.audio.autoeq.AutoEqCsv
import com.example.audio.autoeq.AutoEqRepository
import com.example.audio.autoeq.EffectiveEq
import com.example.audio.eq.BypassModes
import com.example.audio.eq.EqProfile
import com.example.player.dsp.EqPipeline
import com.example.ui.theme.Mx
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** One line of the graph. [values] are dB, one per grid frequency. */
internal class GraphSeries(
    val label: String,
    val values: DoubleArray,
    val color: Color,
    val dashed: Boolean = false,
    val widthDp: Float = 2f
)

private const val F_MIN = 20.0
private const val F_MAX = 20000.0

/**
 * Frequency response of the EQ that is actually being applied.
 *
 *  - "Applied filters": computed from [EqPipeline.effective], the very list the audio engine receives (AutoEq at its
 *    current strength + custom bands + preset), with the same skip rules as the engine. Preamp is a flat level offset
 *    and is not drawn.
 *  - "Headphone (measured)" and "Target": AutoEq's own measurement of the headphone, when the profile came from the
 *    catalogue and the data could be loaded.
 *  - "Corrected": measured + applied, i.e. what you should hear.
 * Without a measurement only the applied filters are shown, and the screen says so.
 */
@Composable
fun EqResponseSection(profile: EqProfile, direct: Boolean, bypass: List<BypassModes.Mode> = emptyList(), clarity: Boolean = false, clarityStrength: Float = 1f,
                      bass: com.example.audio.eq.BassPunch = com.example.audio.eq.BassPunch.OFF) {
    val context: Context = LocalContext.current
    val resolved = remember(profile) { profile.resolve() }
    val effective: EffectiveEq = remember(resolved, direct, clarity, bass, clarityStrength) { EqPipeline.effective(resolved, 0f, direct, clarity, bass, clarityStrength) }
    val grid = remember { EffectiveEq.logGrid(260, F_MIN, F_MAX) }
    val applied = remember(effective) { effective.responseDb(grid, EqPipeline.REFERENCE_RATE) }

    var measurement by remember(profile.autoEqPath) { mutableStateOf<AutoEqCsv.Measurement?>(null) }
    var loading by remember(profile.autoEqPath) { mutableStateOf(false) }
    LaunchedEffect(profile.autoEqPath) {
        measurement = null
        if (profile.autoEqPath.isBlank()) return@LaunchedEffect
        loading = true
        measurement = AutoEqRepository.fetchMeasurement(context, profile.autoEqPath)
        loading = false
    }

    // Loudest point of the applied curve after the total preamp. Above 0 dB the signal can exceed full scale, which
    // the limiter then catches; lowering the preamp keeps the sound cleaner.
    val loudestDb = remember(applied, effective) { (applied.maxOrNull() ?: 0.0) + effective.gainDb }

    val raw = remember(measurement) { measurement?.let { AutoEqCsv.resample(it.freqHz, it.rawDb, grid) } }
    val target = remember(measurement, profile.autoEqProfile) {
        measurement?.takeIf { it.hasTarget() }?.let { AutoEqCsv.resample(it.freqHz, it.targetDb, grid) }
    }?.let { base ->
        val t = com.example.audio.autoeq.AutoEqTuning.read(profile.autoEqProfile)
        DoubleArray(grid.size) { i -> base[i] + t.responseDb(grid[i]) }
    }
    val corrected = remember(raw, applied) { raw?.let { r -> DoubleArray(grid.size) { i -> r[i] + applied[i] } } }

    val colors = MaterialTheme.colorScheme
    val series = remember(applied, raw, target, corrected, colors) {
        buildList {
            if (raw != null) add(GraphSeries("Measured", raw, colors.onSurfaceVariant))
            if (target != null) add(GraphSeries("Target", target, colors.tertiary, dashed = true))
            if (corrected != null) add(GraphSeries("Corrected", corrected, colors.primary, widthDp = 3f))
            add(GraphSeries("EQ", applied, colors.secondary, widthDp = if (corrected == null) 3f else 1.5f))
        }
    }

    // Nothing to draw: every filter is off (or bypassed) and there is no headphone measurement. A flat line says
    // nothing, so show a short explanation instead of an empty graph.
    val nothingToDraw = raw == null && !loading && applied.all { kotlin.math.abs(it) < 1e-6 }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(color = Mx.slab, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
            if (nothingToDraw) {
                Box(Modifier.fillMaxWidth().height(120.dp).padding(16.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (direct) "Nothing is applied while a bypass mode is on."
                        else "The equalizer is off, so there is no curve yet. Turn it on and pick a preset to see the response.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Mx.mist,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            } else {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ResponseCanvas(grid, series, Modifier.fillMaxWidth().height(200.dp))
                    FrequencyAxis(Modifier.fillMaxWidth().height(16.dp))
                    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        series.asReversed().forEach { s -> LegendRow(s) }
                    }
                }
            }
        }
        val note = when {
            direct -> (BypassModes.reason(bypass).ifEmpty { "A bypass mode is on" }) + ": nothing is applied, so the line is flat. Your saved settings are kept."
            loading -> "Loading the headphone's measurement from AutoEq…"
            raw != null ->
                "Corrected = measured response + the filters Mixtape applies right now (the preamp only changes level, " +
                    "so it isn't drawn). Measurement and target are AutoEq's."
            profile.autoEqPath.isNotBlank() ->
                "The measurement couldn't be loaded, so only the applied filters are shown."
            else -> "No measurement for this profile (it was imported or AutoEq is off), so only the applied filters are shown."
        }
        if (!nothingToDraw) {
            Text(note, style = MaterialTheme.typography.bodySmall, color = Mx.mist, modifier = Modifier.padding(horizontal = 8.dp))
        }
        if (!direct && loudestDb > 0.5) {
            // A heads-up, not an error: the limiter already prevents clipping, so this uses the neutral accent colour.
            Text(
                String.format(java.util.Locale.US, "Headroom: the loudest boost is %+.1f dB after the preamps. The limiter prevents clipping, " +
                    "but lowering a preamp will keep peaks cleaner.", loudestDb),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }
    }
}

@Composable
private fun LegendRow(s: GraphSeries) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(color = s.color, shape = CircleShape, modifier = Modifier.size(10.dp)) {}
        Text(s.label, style = MaterialTheme.typography.labelMedium, color = Mx.ink)
    }
}

/** Labels under the plot, placed on the same log scale as the curves. */
@Composable
private fun FrequencyAxis(modifier: Modifier) {
    BoxWithConstraints(modifier = modifier) {
        val labels = listOf(20.0 to "20", 100.0 to "100", 1000.0 to "1k", 10000.0 to "10k")
        labels.forEach { (hz, text) ->
            val x: Dp = maxWidth * xFraction(hz).toFloat()
            Text(
                text,
                style = MaterialTheme.typography.labelSmall,
                color = Mx.mist,
                modifier = Modifier.offset(x = if (hz == F_MIN) 2.dp else x - 8.dp)
            )
        }
        Text(
            "Hz",
            style = MaterialTheme.typography.labelSmall,
            color = Mx.mist,
            modifier = Modifier.align(Alignment.CenterEnd)
        )
    }
}

private fun xFraction(hz: Double): Double = ln(hz / F_MIN) / ln(F_MAX / F_MIN)

@Composable
private fun ResponseCanvas(grid: DoubleArray, series: List<GraphSeries>, modifier: Modifier) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val zeroColor = MaterialTheme.colorScheme.outline

    var lo = Double.MAX_VALUE
    var hi = -Double.MAX_VALUE
    for (s in series) for (v in s.values) if (v.isFinite()) { lo = min(lo, v); hi = max(hi, v) }
    if (lo > hi) { lo = -6.0; hi = 6.0 }
    lo = min(lo, 0.0)
    hi = max(hi, 0.0)
    val step = if (hi - lo > 30.0) 10.0 else 5.0
    var yMin = floor(lo / step) * step
    var yMax = ceil(hi / step) * step
    if (yMax - yMin < 2 * step) { yMin -= step; yMax += step }
    fun yFraction(db: Double): Double = (yMax - db) / (yMax - yMin) // 0 = top

    BoxWithConstraints(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // horizontal dB lines
            var db = yMin
            while (db <= yMax + 1e-9) {
                val y = (yFraction(db) * h).toFloat()
                drawLine(
                    color = if (db == 0.0) zeroColor else gridColor,
                    start = Offset(0f, y), end = Offset(w, y),
                    strokeWidth = if (db == 0.0) 1.5.dp.toPx() else 0.5.dp.toPx()
                )
                db += step
            }
            // vertical frequency lines at 100 Hz, 1 kHz, 10 kHz
            for (hz in doubleArrayOf(100.0, 1000.0, 10000.0)) {
                val x = (xFraction(hz) * w).toFloat()
                drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 0.5.dp.toPx())
            }
            for (s in series) {
                val path = Path()
                var started = false
                for (i in grid.indices) {
                    val v = s.values[i]
                    if (!v.isFinite()) continue
                    val x = (xFraction(grid[i]) * w).toFloat()
                    val y = (yFraction(v.coerceIn(yMin, yMax)) * h).toFloat()
                    if (!started) { path.moveTo(x, y); started = true } else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = s.color,
                    style = Stroke(
                        width = s.widthDp.dp.toPx(),
                        pathEffect = if (s.dashed) PathEffect.dashPathEffect(floatArrayOf(14f, 10f)) else null
                    )
                )
            }
        }
        // dB labels on the left edge
        var db = yMin
        while (db <= yMax + 1e-9) {
            Text(
                text = String.format(java.util.Locale.US, "%+.0f", db),
                style = MaterialTheme.typography.labelSmall,
                color = Mx.mist,
                modifier = Modifier
                    .offset(x = 2.dp, y = (maxHeight * yFraction(db).toFloat()) - 8.dp)
                    .background(Color.Transparent)
            )
            db += step
        }
    }
}
