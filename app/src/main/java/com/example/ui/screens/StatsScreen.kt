package com.example.ui.screens

import com.example.ui.components.mxMarquee
import androidx.compose.foundation.basicMarquee
import com.example.data.model.displayArtists
import com.example.ui.components.rubberBand
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CachedTrackEntity
import com.example.data.model.TrackItem
import com.example.data.model.toTrackItem
import com.example.data.recommend.firstArtistOf
import com.example.data.stats.StatsPeriod
import com.example.ui.components.ArtworkImage
import com.example.ui.components.MxEmptyState
import com.example.ui.components.MxSectionHeader
import com.example.ui.settings.SettingSubscreenScaffold
import com.example.ui.theme.Mx
import com.example.ui.theme.MxShape
import kotlin.math.roundToInt

private data class ArtistStat(
    val name: String,
    val plays: Int,
    val estimatedSeconds: Long,
    val artworkUrl: String
)

private fun podiumColor(index: Int, fallback: Color): Color = when (index) {
    0 -> Color(0xFFFFD54F) // Gold
    1 -> Color(0xFFD8DEE9) // Silver
    2 -> Color(0xFFE09F67) // Bronze
    else -> fallback
}

@Composable
fun StatsScreen(
    playedTracks: List<CachedTrackEntity>,
    likedCount: Int,
    playlistCount: Int,
    downloadCount: Int,
    period: StatsPeriod = StatsPeriod.ALL,
    onPeriodChange: (StatsPeriod) -> Unit = {},
    onPlayTrack: (TrackItem, List<TrackItem>) -> Unit,
    onPlayArtist: (String) -> Unit,
    onBack: () -> Unit,
    insights: com.example.data.stats.ListeningInsights? = null
) {
    val totalPlays = remember(playedTracks) {
        playedTracks.sumOf { it.playCount }.coerceAtLeast(1)
    }
    val rawTotalPlays = remember(playedTracks) {
        playedTracks.sumOf { it.playCount }
    }
    val estimatedSeconds = remember(playedTracks) {
        playedTracks.sumOf { it.playCount.toLong() * it.durationSeconds.coerceAtLeast(0).toLong() }
    }
    val uniqueArtistsCount = remember(playedTracks) {
        playedTracks.mapNotNull { firstArtistOf(it.artist).ifBlank { it.artist }.takeIf(String::isNotBlank) }.distinct().size
    }
    val topArtists = remember(playedTracks) {
        playedTracks
            .filter { it.artist.isNotBlank() }
            .groupBy { firstArtistOf(it.artist).ifBlank { it.artist } }
            .map { (artist, tracks) ->
                val leadArt = tracks.maxByOrNull { it.playCount }?.thumbnailUrl.orEmpty()
                ArtistStat(
                    name = artist,
                    plays = tracks.sumOf { it.playCount },
                    estimatedSeconds = tracks.sumOf { it.playCount.toLong() * it.durationSeconds.coerceAtLeast(0).toLong() },
                    artworkUrl = leadArt
                )
            }
            .sortedByDescending { it.plays }
            .take(8)
    }
    val topSongs = remember(playedTracks) {
        playedTracks.take(15)
    }
    val topSongItems = remember(topSongs) {
        topSongs.map { it.toTrackItem() }
    }
    val maxArtistPlays = topArtists.firstOrNull()?.plays?.coerceAtLeast(1) ?: 1

    var animateBars by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { animateBars = true }

    SettingSubscreenScaffold(
        title = "Listening Stats",
        onBack = onBack
    ) { paddingValues ->
        if (playedTracks.isEmpty()) {
            Column(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
                PeriodChips(period, onPeriodChange)
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    MxEmptyState(
                        icon = Icons.AutoMirrored.Filled.TrendingUp,
                        title = if (period == StatsPeriod.ALL) "No listening stats yet" else "Nothing in this period yet",
                        body = "Play songs in Mixtape and your top tracks, artists, and estimated listening time will appear here."
                    )
                }
            }
            return@SettingSubscreenScaffold
        }

        val scheme = MaterialTheme.colorScheme
        LazyColumn(
            modifier = Modifier.fillMaxSize().rubberBand().padding(paddingValues).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            item(key = "stats_period") { PeriodChips(period, onPeriodChange) }

            item(key = "stats_hero") {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(scheme.primaryContainer).padding(24.dp)
                ) {
                    Text("Listening time", style = MaterialTheme.typography.titleSmall, color = scheme.onPrimaryContainer)
                    Text(
                        formatListeningDuration(estimatedSeconds),
                        style = MaterialTheme.typography.displayLarge.copy(fontWeight = FontWeight.ExtraBold),
                        color = scheme.onPrimaryContainer
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = {
                        val mix = topSongItems.shuffled()
                        onPlayTrack(mix.first(), mix)
                    }) {
                        Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Shuffle top songs")
                    }
                }
            }

            if (insights != null) item(key = "stats_top_day") {
                Row(
                    Modifier.padding(top = 5.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .background(scheme.secondaryContainer).padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Most listening day", style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSecondaryContainer, modifier = Modifier.weight(1f))
                    Text(WeekdayNames[insights.favouriteWeekday], style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = scheme.onSecondaryContainer)
                }
            }

            if (insights != null && insights.dayPartMs.sum() > 0L) item(key = "stats_day_part") {
                val names = listOf("Morning", "Afternoon", "Evening", "Night")
                val most = insights.dayPartMs.max()
                val total = insights.dayPartMs.sum()
                Column(
                    Modifier.padding(top = 5.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .background(scheme.surfaceContainerHigh).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Most listening time: ${names[insights.dayPartMs.indexOf(most)]}",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = scheme.onSurface)
                    names.forEachIndexed { i, name ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, Modifier.width(92.dp), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                            Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(scheme.surfaceContainerLow)) {
                                Box(Modifier.fillMaxWidth(insights.dayPartMs[i].toFloat() / most).height(10.dp).background(scheme.primary))
                            }
                            Text("${insights.dayPartMs[i] * 100 / total}%", Modifier.width(44.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                style = MaterialTheme.typography.labelMedium, color = scheme.onSurface)
                        }
                    }
                }
            }

            item(key = "stats_tiles") {
                Column(Modifier.padding(top = 5.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile("Plays", rawTotalPlays.toString(), Icons.Filled.PlayArrow, Modifier.weight(1f))
                        StatTile("Songs", playedTracks.size.toString(), Icons.Filled.MusicNote, Modifier.weight(1f))
                        StatTile("Artists", uniqueArtistsCount.toString(), Icons.AutoMirrored.Filled.TrendingUp, Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile("Liked", likedCount.toString(), Icons.Filled.Favorite, Modifier.weight(1f))
                        StatTile("Playlists", playlistCount.toString(), Icons.Filled.LibraryMusic, Modifier.weight(1f))
                        StatTile("Offline", downloadCount.toString(), Icons.Filled.DownloadDone, Modifier.weight(1f))
                    }
                }
            }

            if (insights != null) {
                item(key = "stats_insights_header") { StatsHeader("Your habits") }
                item(key = "stats_insights") { StatsInsights(insights) }
            }

            if (topArtists.isNotEmpty()) {
                item(key = "top_artists_header") { StatsHeader("Top artists") }
                itemsIndexed(topArtists, key = { _, a -> "artist_${a.name}" }) { index, artist ->
                    val imageContext = androidx.compose.ui.platform.LocalContext.current
                    val image by androidx.compose.runtime.produceState(artist.artworkUrl, artist.name) {
                        com.example.data.music.ArtistImages.find(imageContext, artist.name)?.let { value = it }
                    }
                    val progress by animateFloatAsState(
                        if (animateBars) (artist.plays.toFloat() / maxArtistPlays).coerceIn(0.04f, 1f) else 0f,
                        tween(600, easing = FastOutSlowInEasing), label = "artist_bar"
                    )
                    StatsRow(index, topArtists.size, { onPlayArtist(artist.name) }) {
                        ArtworkImage(url = image, contentDescription = artist.name, decodeSizePx = 128, shape = CircleShape, modifier = Modifier.size(48.dp))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    artist.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                                    color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    if (artist.plays == 1) "1 play" else "${artist.plays} plays",
                                    style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant
                                )
                            }
                            Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(scheme.secondaryContainer)) {
                                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().clip(CircleShape).background(scheme.primary))
                            }
                        }
                    }
                }
            }

            if (topSongs.isNotEmpty()) {
                item(key = "top_songs_header") { StatsHeader("Most played") }
                itemsIndexed(topSongs, key = { _, song -> "song_${song.videoId}" }) { index, song ->
                    StatsRow(index, topSongs.size, { onPlayTrack(topSongItems[index], topSongItems) }) {
                        Text(
                            "${index + 1}", Modifier.width(28.dp), style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold, color = if (index < 3) scheme.primary else scheme.onSurfaceVariant
                        )
                        ArtworkImage(url = song.thumbnailUrl, contentDescription = song.title, shape = RoundedCornerShape(3.dp), modifier = Modifier.size(52.dp))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(song.title, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(displayArtists(song.artist), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("${song.playCount}\u00d7", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatsHeader(title: String) {
    Text(
        title, Modifier.padding(start = 8.dp, top = 18.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface
    )
}

/** One row of a grouped list: large corners at the two ends, small ones in between. */
@Composable
private fun StatsRow(index: Int, count: Int, onClick: () -> Unit, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val top = if (index == 0) 24.dp else 6.dp
    val bottom = if (index == count - 1) 24.dp else 6.dp
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(top, top, bottom, bottom))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

/** Connected button group: the selected period turns into a full pill. */
@Composable
private fun PeriodChips(period: StatsPeriod, onChange: (StatsPeriod) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        StatsPeriod.values().forEach { p ->
            val on = p == period
            val corner by androidx.compose.animation.core.animateDpAsState(if (on) 20.dp else 8.dp, label = "period_corner")
            Box(
                Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(corner))
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable { onChange(p) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    p.label, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, icon: ImageVector, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.clip(RoundedCornerShape(24.dp)).background(scheme.surfaceContainer).padding(16.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = scheme.primary)
        Spacer(Modifier.height(10.dp))
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, maxLines = 1)
    }
}

private fun formatListeningDuration(totalSeconds: Long): String {
    if (totalSeconds <= 0L) return "0m"
    val totalMinutes = totalSeconds / 60L
    if (totalMinutes < 1L) return "< 1m"
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0L && minutes > 0L -> "${hours}h ${minutes}m"
        hours > 0L -> "${hours}h"
        else -> "${minutes}m"
    }
}
