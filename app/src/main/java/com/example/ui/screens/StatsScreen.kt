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
    onBack: () -> Unit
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

        val accent = MaterialTheme.colorScheme.primary
        val heroBg = if (com.example.ui.theme.LocalMaterial3Ui.current) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            Mx.slab
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .rubberBand()
                .padding(paddingValues),
            contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp)
        ) {
            item(key = "stats_period") { PeriodChips(period, onPeriodChange) }

            item(key = "stats_hero") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = heroBg,
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Box(
                        modifier = Modifier.background(
                            Brush.linearGradient(
                                listOf(
                                    accent.copy(alpha = 0.22f),
                                    Color.Transparent,
                                    accent.copy(alpha = 0.08f)
                                )
                            )
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = accent.copy(alpha = 0.20f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "Your Listening Recap",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = accent
                                        )
                                    }
                                }

                                if (topSongItems.isNotEmpty()) {
                                    Button(
                                        onClick = {
                                            val mix = topSongItems.shuffled()
                                            onPlayTrack(mix.first(), mix)
                                        },
                                        shape = CircleShape,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = accent,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Icon(Icons.Rounded.Shuffle, null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Shuffle Mix", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                                    }
                                }
                            }

                            Column {
                                Text(
                                    text = formatListeningDuration(estimatedSeconds),
                                    style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.ExtraBold),
                                    color = Mx.ink
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "$rawTotalPlays plays across ${playedTracks.size} tracks and $uniqueArtistsCount artists",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Mx.mist
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                StatTile(
                                    label = "Total plays",
                                    value = rawTotalPlays.toString(),
                                    icon = Icons.Filled.PlayArrow,
                                    tint = accent,
                                    modifier = Modifier.weight(1f)
                                )
                                StatTile(
                                    label = "Artists",
                                    value = uniqueArtistsCount.toString(),
                                    icon = Icons.AutoMirrored.Filled.TrendingUp,
                                    tint = accent,
                                    modifier = Modifier.weight(1f)
                                )
                                StatTile(
                                    label = "Songs",
                                    value = playedTracks.size.toString(),
                                    icon = Icons.Filled.MusicNote,
                                    tint = accent,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                StatTile(
                                    label = "Liked",
                                    value = likedCount.toString(),
                                    icon = Icons.Filled.Favorite,
                                    tint = Color(0xFFFF4D6D),
                                    modifier = Modifier.weight(1f)
                                )
                                StatTile(
                                    label = "Playlists",
                                    value = playlistCount.toString(),
                                    icon = Icons.Filled.LibraryMusic,
                                    tint = accent,
                                    modifier = Modifier.weight(1f)
                                )
                                StatTile(
                                    label = "Offline",
                                    value = downloadCount.toString(),
                                    icon = Icons.Filled.DownloadDone,
                                    tint = Color(0xFF34C759),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // Spotlight #1 Song
            val leadSong = topSongs.firstOrNull()
            val leadTrack = topSongItems.firstOrNull()
            if (leadSong != null && leadTrack != null) {
                item(key = "top_song_spotlight") {
                    MxSectionHeader(
                        title = "Top replay",
                        subtitle = "Your #1 most-played track"
                    )
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = heroBg,
                        border = BorderStroke(1.dp, Color(0xFFFFD54F).copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .clickable { onPlayTrack(leadTrack, topSongItems) }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(
                                url = leadSong.thumbnailUrl,
                                contentDescription = leadSong.title,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.size(66.dp)
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "#1 \u2022 ${if (leadSong.playCount == 1) "1 play" else "${leadSong.playCount} plays"}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color(0xFFFFD54F)
                                )
                                Spacer(Modifier.height(2.dp))
                                com.example.ui.components.SongTitleWithExplicit(
                                    title = leadSong.title,
                                    isExplicit = leadSong.isExplicit,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Mx.ink
                                )
                                Text(
                                    text = displayArtists(leadSong.artist),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Mx.mist,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = accent
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "Play top song",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(8.dp).size(22.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (topArtists.isNotEmpty()) {
                item(key = "top_artists_header") {
                    MxSectionHeader(
                        title = "Top artists",
                        subtitle = "Tap any artist to start their personalized radio"
                    )
                }
                itemsIndexed(
                    items = topArtists,
                    key = { _, artist -> "artist_${artist.name}" }, contentType = { _, _ -> "StatsScreen_387" }
                ) { index, artist ->
                    val targetFraction = (artist.plays.toFloat() / maxArtistPlays.toFloat()).coerceIn(0.08f, 1f)
                    val animatedFraction by animateFloatAsState(
                        targetValue = if (animateBars) targetFraction else 0f,
                        animationSpec = tween(durationMillis = 550 + index * 45, easing = FastOutSlowInEasing),
                        label = "artist_bar_$index"
                    )
                    val sharePct = ((artist.plays.toFloat() / totalPlays.toFloat()) * 100f).roundToInt().coerceAtLeast(1)
                    val rankTint = podiumColor(index, Mx.fog)

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = heroBg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { onPlayArtist(artist.name) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.width(28.dp)) {
                                Text(
                                    text = "#${index + 1}",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                                    color = rankTint
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            val imageContext = androidx.compose.ui.platform.LocalContext.current
                            val artistImage by androidx.compose.runtime.produceState(artist.artworkUrl, artist.name) {
                                com.example.data.music.ArtistImages.find(imageContext, artist.name)?.let { value = it }
                            }
                            if (artistImage.isNotBlank()) {
                                ArtworkImage(
                                    url = artistImage,
                                    contentDescription = artist.name,
                                    decodeSizePx = 128,
                                    shape = CircleShape,
                                    modifier = Modifier.size(40.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = artist.name,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = Mx.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).mxMarquee()
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = buildString {
                                            append(if (artist.plays == 1) "1 play" else "${artist.plays} plays")
                                            append(" ($sharePct%)")
                                            if (artist.estimatedSeconds >= 60L) {
                                                append(" \u2022 ")
                                                append(formatListeningDuration(artist.estimatedSeconds))
                                            }
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Mx.mist
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(CircleShape)
                                        .background(Mx.slabHigh)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(animatedFraction)
                                            .fillMaxHeight()
                                            .clip(CircleShape)
                                            .background(if (index == 0) rankTint else accent)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (topSongs.isNotEmpty()) {
                item(key = "top_songs_header") {
                    MxSectionHeader(
                        title = "Most played songs",
                        subtitle = "Top ${topSongs.size} from your local play history"
                    )
                }
                itemsIndexed(
                    items = topSongs,
                    key = { _, song -> "song_${song.videoId}" }, contentType = { _, _ -> "StatsScreen_489" }
                ) { index, song ->
                    val trackItem = topSongItems[index]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPlayTrack(trackItem, topSongItems) }
                            .padding(horizontal = 16.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                            color = podiumColor(index, Mx.fog),
                            modifier = Modifier.width(26.dp)
                        )
                        ArtworkImage(
                            url = song.thumbnailUrl,
                            contentDescription = song.title,
                            shape = MxShape.cover,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = Mx.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                            )
                            Text(
                                text = displayArtists(song.artist),
                                style = MaterialTheme.typography.bodySmall,
                                color = Mx.mist,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Mx.slabHigh
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (index == 0) Icons.Filled.PlayArrow else Icons.Filled.MusicNote,
                                    contentDescription = null,
                                    tint = podiumColor(index, accent),
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = if (song.playCount == 1) "1 play" else "${song.playCount} plays",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Mx.ink
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeriodChips(period: StatsPeriod, onChange: (StatsPeriod) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StatsPeriod.values().forEach { p ->
            val on = p == period
            Surface(
                shape = CircleShape,
                color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                modifier = Modifier.clickable { onChange(p) }
            ) {
                Text(
                    text = p.label,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Mx.slabHigh.copy(alpha = 0.72f))
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
            color = Mx.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Mx.mist,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
