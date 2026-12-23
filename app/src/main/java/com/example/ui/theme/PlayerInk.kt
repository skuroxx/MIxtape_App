package com.example.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * The foreground colour of the two "artwork" pages, which used to be hardcoded white. They are plain snapshot state so
 * they can be read anywhere (composables, draw blocks, default arguments) and whatever reads them updates by itself.
 */
object ArtworkPageInk {
    val Dark = Color(0xFF15151A)
    var player by mutableStateOf(Color.White)
    var album by mutableStateOf(Color.White)
}

/** Player and lyrics: white on the dark player, near-black on the light one. Stays white over video and in Theater. */
val playerInk: Color get() = ArtworkPageInk.player

/** What sits "behind" [playerInk]: black for the dark player, white for the light one. */
val playerPaper: Color get() = if (ArtworkPageInk.player == Color.White) Color.Black else Color.White

val albumInk: Color get() = ArtworkPageInk.album
