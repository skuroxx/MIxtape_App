package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import com.example.data.model.TrackItem

/** Opens the album / artist page of a song. Provided once by the app shell; screens just call it. */
class TrackNavigation(
    val openAlbum: (TrackItem) -> Unit = {},
    val openArtist: (TrackItem) -> Unit = {}
)

val LocalTrackNavigation = compositionLocalOf { TrackNavigation() }

fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier = clickable(
    interactionSource = null, indication = null, onClick = onClick
)

@androidx.compose.runtime.Composable
fun Modifier.openAlbumOnTap(track: TrackItem): Modifier {
    val nav = LocalTrackNavigation.current
    return clickableNoRipple { nav.openAlbum(track) }
}

@androidx.compose.runtime.Composable
fun Modifier.openArtistOnTap(track: TrackItem): Modifier {
    val nav = LocalTrackNavigation.current
    return clickableNoRipple { nav.openArtist(track) }
}
