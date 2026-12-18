package com.example.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import com.example.canvas.CanvasArtwork
import com.example.canvas.CanvasArtworkPlayer
import com.example.canvas.CanvasServices
import com.example.data.model.TrackItem
import kotlinx.coroutines.delay

/**
 * Edge-to-edge playlist / album / mix hero: the static cover, with the first song's animated artwork (Apple Music /
 * Spotify canvas, same resolver + cache as the player) fading in over it once it renders. Any failure keeps the cover.
 */
@Composable
fun HeroArtwork(
    track: TrackItem?,
    url: String,
    motion: Boolean,
    blendColor: Color,
    modifier: Modifier = Modifier
) {
    val appContext = LocalContext.current.applicationContext
    val canvas by produceState<CanvasArtwork?>(null, track?.videoId, motion) {
        value = null
        if (motion && track != null) {
            delay(400) // let the screen transition settle first
            value = CanvasServices.resolver(appContext).resolve(track).getOrNull()
        }
    }
    var failed by remember(canvas?.videoUrl) { mutableStateOf(false) }
    Box(modifier.clipToBounds()) {
        ArtworkImage(
            url = url,
            contentDescription = track?.title.orEmpty(),
            modifier = Modifier.fillMaxSize(),
            shape = RectangleShape,
            decodeSizePx = 1080
        )
        val c = canvas
        if (c != null && !failed) {
            // shortcut: loops whenever the page is open (isMusicPlaying = true); tie to playback if that feels busy
            CanvasArtworkPlayer(
                artwork = c,
                isMusicPlaying = true,
                onError = { failed = true },
                blendColor = blendColor,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
