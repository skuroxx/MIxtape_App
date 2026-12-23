package com.example.ui.screens

import com.example.ui.components.mxMarquee
import androidx.compose.ui.graphics.luminance
import com.example.ui.theme.albumInk
import androidx.compose.foundation.basicMarquee
import com.example.data.model.displayArtists
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.BrowseCollectionDetail
import com.example.data.model.PlaybackState
import com.example.data.model.TrackItem
import com.example.ui.components.AnimatedEqualizerBars
import com.example.ui.components.ArtworkImage
import com.example.ui.components.HeroArtwork
import com.example.ui.components.RubberBandState
import com.example.ui.components.SharedCover
import com.example.ui.components.SongTitleWithExplicit
import com.example.ui.components.glassSurface
import com.example.ui.components.rememberCanonicalArtUrl
import com.example.ui.components.rubberBandHeroStretch
import com.example.ui.components.sharedCover
import com.example.ui.theme.MxShape

/** "Artist" line of the album page: the first song's artist, as Apple Music shows it under the title. */
internal fun albumArtistLine(detail: BrowseCollectionDetail): String =
    detail.tracks.firstOrNull()?.artist?.takeIf { it.isNotBlank() } ?: ""

/** The small meta line under the artist: the page subtitle without the artist (it has its own line). */
internal fun albumMetaLine(subtitle: String, artist: String): String =
    subtitle.split(Regex("\\s*[\\u2022\\u00B7|]\\s*"))
        .filter { it.isNotBlank() && !it.trim().equals(artist.trim(), ignoreCase = true) }
        .joinToString(" \u00B7 ")

/** "12 songs, 38 minutes", like the footer of an Apple Music album. */
internal fun albumFooterText(tracks: List<TrackItem>): String {
    if (tracks.isEmpty()) return ""
    val songs = if (tracks.size == 1) "1 song" else "${tracks.size} songs"
    val minutes = tracks.sumOf { it.durationSeconds } / 60
    return if (minutes > 0) "$songs, $minutes minutes" else songs
}

/**
 * Apple Music style album page: a square (1:1) cover across the full width, from the very top of the screen, whose lower
 * part melts into [backdrop]; title, artist and meta are centred over that melt. Items are added to the host LazyColumn.
 */
@OptIn(ExperimentalFoundationApi::class)
internal fun LazyListScope.appleAlbumItems(
    detail: BrowseCollectionDetail,
    displayedTracks: List<TrackItem>,
    allTracks: List<TrackItem>,
    style: AlbumScreenStyle,
    backdrop: Color,
    glassTint: Color,
    motionArtwork: Boolean,
    rubber: RubberBandState,
    playbackState: PlaybackState,
    savedToLibrary: Boolean,
    onPlayQueue: (List<TrackItem>, Int, Boolean) -> Unit,
    onSaveToLibrary: () -> Unit,
    onOpenTrackSheet: (TrackItem) -> Unit,
    betweenActionsAndTracks: LazyListScope.() -> Unit = {}
) {
    val artist = albumArtistLine(detail)
    val meta = albumMetaLine(detail.subtitle, artist)
    // text on the Play pill: the pill is albumInk, so this is its opposite
    val onBackdrop = if (backdrop.luminance() > 0.5f) backdrop else lerp(backdrop, Color.Black, 0.38f)

    item(key = "detail_hero") {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            HeroArtwork(
                track = detail.tracks.firstOrNull(),
                url = detail.thumbnailUrl,
                motion = motionArtwork,
                blendColor = backdrop,
                modifier = Modifier.fillMaxSize().rubberBandHeroStretch(rubber)
                    .sharedCover(SharedCover.armedKey ?: "cover/none")
            )
            // top scrim keeps the status bar and the round buttons readable; the lower part melts into the page colour
            val meltStart = (1f - style.artFade).coerceAtLeast(0.2f)
            Box(
                Modifier.fillMaxSize().rubberBandHeroStretch(rubber).background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.30f),
                        0.16f to Color.Transparent,
                        meltStart to Color.Transparent,
                        (meltStart + (1f - meltStart) * 0.55f) to backdrop.copy(alpha = 0.72f),
                        1f to backdrop
                    )
                )
            )
            Column(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = detail.title,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, lineHeight = 26.sp),
                    fontWeight = FontWeight.Bold,
                    color = albumInk,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.mxMarquee()
                )
                if (artist.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = artist,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 19.sp),
                        color = lerp(backdrop, albumInk, 0.78f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                    )
                }
                if (meta.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                        color = albumInk.copy(alpha = 0.72f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }

    // Shuffle (left) | Play (white pill) | Add to library (right)
    item(key = "detail_actions") {
        if (detail.tracks.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(44.dp).glassSurface(CircleShape, tint = glassTint, tintAlpha = 0.30f)
                        .clickable { onPlayQueue(allTracks, 0, true) }.testTag("detail_shuffle_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Shuffle, stringResource(R.string.action_shuffle), tint = albumInk, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(14.dp))
                Row(
                    modifier = Modifier.width(172.dp).height(44.dp).clip(CircleShape).background(albumInk)
                        .clickable { onPlayQueue(allTracks, 0, false) }.testTag("detail_play_all_btn"),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.PlayArrow, null, tint = onBackdrop, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Play", color = onBackdrop, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.width(14.dp))
                Box(
                    modifier = Modifier.size(44.dp).glassSurface(CircleShape, tint = glassTint, tintAlpha = 0.30f)
                        .clickable(enabled = !savedToLibrary, onClick = onSaveToLibrary).testTag("detail_add_btn")
                        .semantics { contentDescription = if (savedToLibrary) "Added to library" else "Add to library" },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (savedToLibrary) Icons.Filled.Check else Icons.Filled.Add, null,
                        tint = albumInk, modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }

    betweenActionsAndTracks()

    if (detail.description.isNotBlank()) {
        item(key = "detail_meta") {
            Text(
                text = detail.description,
                style = MaterialTheme.typography.bodySmall,
                color = albumInk.copy(alpha = 0.72f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp)
            )
        }
    }

    if (displayedTracks.isEmpty()) {
        item(key = "detail_empty") {
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("No playable tracks found.", style = MaterialTheme.typography.bodyLarge, color = albumInk.copy(alpha = 0.65f))
            }
        }
    } else {
        val withCovers = style.trackStyle == "Covers"
        itemsIndexed(displayedTracks, key = { idx, t -> "${t.videoId}_$idx" }, contentType = { _, _ -> "apple_album_row" }) { index, track ->
            val isCurrent = playbackState.currentTrack?.videoId == track.videoId
            // compilations: show the artist under the title only when it is not the album's artist
            val showArtist = track.artist.isNotBlank() && !track.artist.equals(artist, ignoreCase = true)
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .combinedClickable(
                            onClick = { onPlayQueue(allTracks, allTracks.indexOfFirst { it.videoId == track.videoId }.coerceAtLeast(0), false) },
                            onLongClick = { onOpenTrackSheet(track) }
                        )
                        .padding(start = 20.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (withCovers) {
                        Box(Modifier.size(44.dp)) {
                            ArtworkImage(
                                url = rememberCanonicalArtUrl(track),
                                contentDescription = track.title,
                                shape = MxShape.cover,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (isCurrent) {
                                Box(
                                    Modifier.fillMaxSize().clip(MxShape.cover).background(Color.Black.copy(alpha = 0.5f)),
                                    contentAlignment = Alignment.Center
                                ) { AnimatedEqualizerBars(isPlaying = playbackState.isPlaying, barColor = Color.White) }
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                    } else {
                        Box(Modifier.width(30.dp).height(24.dp), contentAlignment = Alignment.CenterStart) {
                            if (isCurrent) {
                                AnimatedEqualizerBars(isPlaying = playbackState.isPlaying, barColor = Color.White)
                            } else {
                                Text("${index + 1}", color = albumInk.copy(alpha = 0.62f), fontSize = 15.sp)
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        SongTitleWithExplicit(
                            title = track.title,
                            isExplicit = track.isExplicit,
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal),
                            color = albumInk,
                            badgeContainerColor = albumInk.copy(alpha = 0.22f),
                            badgeContentColor = albumInk
                        )
                        if (showArtist) {
                            Text(
                                text = displayArtists(track.artist),
                                style = MaterialTheme.typography.bodySmall,
                                color = albumInk.copy(alpha = 0.66f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = androidx.compose.ui.Modifier.mxMarquee()
                            )
                        }
                    }
                    IconButton(onClick = { onOpenTrackSheet(track) }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Filled.MoreHoriz, "Track options", tint = albumInk.copy(alpha = 0.88f), modifier = Modifier.size(22.dp))
                    }
                }
                if (index < displayedTracks.lastIndex) {
                    Box(
                        Modifier.fillMaxWidth()
                            .padding(start = if (withCovers) 78.dp else 58.dp, end = 20.dp)
                            .height(0.5.dp).background(albumInk.copy(alpha = 0.18f))
                    )
                }
            }
        }
        val footer = albumFooterText(displayedTracks)
        if (footer.isNotEmpty()) {
            item(key = "detail_footer") {
                Text(
                    text = footer,
                    style = MaterialTheme.typography.bodySmall,
                    color = albumInk.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, top = 14.dp, end = 20.dp)
                )
            }
        }
    }
}
