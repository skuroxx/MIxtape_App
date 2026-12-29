package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.stats.ListeningInsights
import com.example.ui.components.ArtworkImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal val WeekdayNames = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

private fun formatDay(day: Long, pattern: String): String =
    SimpleDateFormat(pattern, Locale.getDefault())
        .apply { timeZone = TimeZone.getTimeZone("UTC") }
        .format(Date(day * 86_400_000L))

private fun plays(count: Int) = if (count == 1) "1 play" else "$count plays"

/** A solid Material 3 card: no gradients, no see-through fills. */
@Composable
private fun InsightCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(24.dp))
            .background(scheme.surfaceContainer.compositeOver(scheme.background))
            .padding(16.dp)
    ) { content() }
}

@Composable
private fun CardTitle(title: String, value: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface
        )
        Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
    Spacer(Modifier.height(12.dp))
}

@Composable
internal fun StatsInsights(insights: ListeningInsights) {
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DailyChart(insights)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Figure("Streak", "${insights.currentStreak} d", "Longest ${insights.longestStreak} d", Modifier.weight(1f))
            val minutes = insights.averageSessionSeconds / 60
            Figure("Avg session", "$minutes min", "${insights.sessions} sessions", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Figure("Best week", formatDay(insights.bestWeekStart, "d MMM"), plays(insights.bestWeekPlays), Modifier.weight(1f))
            Figure("Best month", formatDay(insights.bestMonthDay, "MMM yyyy"), plays(insights.bestMonthPlays), Modifier.weight(1f))
        }
        FavouriteDay(insights)
        Heatmap(insights)
        if (insights.onRepeat.isNotEmpty()) OnRepeat(insights)
    }
}

@Composable
private fun Figure(label: String, value: String, detail: String, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    InsightCard(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 1)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = scheme.primary, maxLines = 1)
    }
}

/** Bars that grow one after another. */
@Composable
private fun Bars(values: List<Int>, selected: Int, height: Int, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val grow = remember { Animatable(0f) }
    LaunchedEffect(values) {
        grow.snapTo(0f)
        grow.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
    }
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().height(height.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        values.forEachIndexed { index, value ->
            Box(
                Modifier.weight(1f).fillMaxHeight().clickable { onSelect(index) },
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    Modifier.fillMaxWidth()
                        // empty days keep a stub, so the axis stays readable
                        .fillMaxHeight((value.toFloat() / max).coerceAtLeast(0.04f))
                        .graphicsLayer {
                            val delay = index * 0.4f / values.size
                            scaleY = ((grow.value - delay) / 0.6f).coerceIn(0f, 1f)
                            transformOrigin = TransformOrigin(0.5f, 1f)
                        }
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (index == selected) scheme.primary else scheme.secondaryContainer.compositeOver(scheme.background))
                )
            }
        }
    }
}

@Composable
private fun DailyChart(insights: ListeningInsights) {
    val days = insights.recentDays
    var selected by remember(days) { mutableIntStateOf(days.lastIndex) }
    val day = insights.today - (days.lastIndex - selected)
    InsightCard {
        CardTitle("Plays per day", "${formatDay(day, "EEE d MMM")}: ${plays(days[selected])}")
        Bars(days, selected, 140) { selected = it }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            val style = MaterialTheme.typography.labelSmall
            val color = MaterialTheme.colorScheme.onSurfaceVariant
            Text(formatDay(insights.today - days.lastIndex, "d MMM"), Modifier.weight(1f), style = style, color = color)
            Text("Today", style = style, color = color)
        }
    }
}

@Composable
private fun FavouriteDay(insights: ListeningInsights) {
    var selected by remember(insights) { mutableIntStateOf(insights.favouriteWeekday) }
    InsightCard {
        CardTitle("Favourite day: ${WeekdayNames[insights.favouriteWeekday]}", plays(insights.weekdayPlays[selected]))
        Bars(insights.weekdayPlays, selected, 80) { selected = it }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            WeekdayNames.forEach {
                Text(
                    it.take(1), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
    }
}

/** Twelve weeks as a contribution grid: a column per week, Monday at the top. */
@Composable
private fun Heatmap(insights: ListeningInsights) {
    val scheme = MaterialTheme.colorScheme
    val cells = insights.heatmap
    val max = (cells.maxOrNull() ?: 0).coerceAtLeast(1)
    val empty = scheme.surfaceContainerHighest.compositeOver(scheme.background)
    fun shade(count: Int): Color = when {
        count <= 0 -> empty
        else -> lerp(empty, scheme.primary, 0.25f + 0.25f * ((count * 3 + max - 1) / max).coerceIn(1, 3))
    }
    val gridStart = insights.today - ListeningInsights.weekdayOf(insights.today) - (ListeningInsights.WEEKS - 1) * 7
    var picked by remember(insights) { mutableIntStateOf((insights.today - gridStart).toInt()) }
    InsightCard {
        CardTitle("Last 12 weeks", "${formatDay(gridStart + picked, "d MMM")}: ${plays(cells[picked].coerceAtLeast(0))}")
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (week in 0 until ListeningInsights.WEEKS) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (weekday in 0 until 7) {
                        val index = week * 7 + weekday
                        val count = cells[index]
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(5.dp))
                                .background(if (count < 0) Color.Transparent else shade(count))
                                .clickable(enabled = count >= 0) { picked = index }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val style = MaterialTheme.typography.labelSmall
            Text("Less", style = style, color = scheme.onSurfaceVariant)
            listOf(0, (max + 2) / 3, (2 * max + 2) / 3, max).forEach {
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(shade(it)))
            }
            Text("More", style = style, color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun OnRepeat(insights: ListeningInsights) {
    val scheme = MaterialTheme.colorScheme
    InsightCard {
        CardTitle("On repeat this month")
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            insights.onRepeat.forEach { (song, count) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ArtworkImage(
                        url = song.artworkUrl, contentDescription = song.title,
                        shape = RoundedCornerShape(3.dp), modifier = Modifier.size(46.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.title, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artist, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("$count\u00d7", style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                }
            }
        }
    }
}
