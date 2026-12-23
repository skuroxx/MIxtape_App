package com.example.ui.screens

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.example.data.model.UserSettings

val AlbumColorModes = listOf("Artwork", "Vivid", "Dark", "Black")
val AlbumTrackStyles = listOf("Numbers", "Covers")

/** Settings > Appearance > Album Screen, as one value so DetailScreen takes a single parameter. */
@Immutable
data class AlbumScreenStyle(
    val apple: Boolean = true,
    val colorMode: String = "Artwork",
    val colorStrength: Float = 0.85f,
    val artFade: Float = 0.45f,
    val trackStyle: String = "Numbers"
) {
    companion object {
        fun from(s: UserSettings) = AlbumScreenStyle(
            apple = s.albumAppleLayout,
            colorMode = s.albumColorMode,
            colorStrength = UserSettings().albumColorStrength,
            artFade = UserSettings().albumArtFade,
            trackStyle = s.albumTrackStyle
        )
    }
}

/** The page colour for the Apple-style album screen, from the cover's dominant colour. */
fun albumBackdropColor(cover: Color, style: AlbumScreenStyle): Color {
    val floor = Color(0xFF0B0B0F)
    val base = when (style.colorMode) {
        "Black" -> return Color.Black
        "Vivid" -> adjustHsv(cover, satMul = 1.25f, minSat = 0.55f, minVal = 0.62f, maxVal = 0.92f)
        "Dark" -> adjustHsv(cover, satMul = 1f, minSat = 0f, minVal = 0.18f, maxVal = 0.34f)
        else -> adjustHsv(cover, satMul = 1f, minSat = 0f, minVal = 0.38f, maxVal = 0.92f)
    }
    return lerp(floor, base, style.colorStrength.coerceIn(0.2f, 1f))
}

private fun adjustHsv(c: Color, satMul: Float, minSat: Float, minVal: Float, maxVal: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(
        android.graphics.Color.rgb((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt()), hsv
    )
    // greys (cover with no real colour) stay grey instead of picking up a random hue
    hsv[1] = if (hsv[1] < 0.06f) hsv[1] else (hsv[1] * satMul).coerceIn(minSat, 1f)
    hsv[2] = hsv[2].coerceIn(minVal, maxVal)
    return Color(android.graphics.Color.HSVToColor(hsv))
}
