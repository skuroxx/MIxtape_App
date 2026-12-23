package com.example.ui.components

/**
 * Height of the edge-to-edge artwork frame, in dp. Apple Music motion art is 3:4 on phones and 1:1 on larger
 * screens; a square video stays square so it is not cropped. Capped so the controls always keep room.
 */
fun edgeArtHeightDp(widthDp: Float, heightDp: Float, sourceAspect: Float? = null): Float {
    val square = widthDp >= 600f || (sourceAspect != null && sourceAspect >= 0.9f)
    val aspect = if (square) 1f else 0.75f
    return minOf(widthDp / aspect, heightDp * 0.68f)
}

data class ClassicalTitle(val composer: String?, val work: String, val movement: String?)

private val MOVEMENT = Regex("""^(.+?)\s*(?::|\s[-–—])\s*([IVX]+\.\s*.+)$""")

/** Splits "Composer: Work: II. Movement". A title without a numbered movement is returned whole. */
fun parseClassicalTitle(title: String): ClassicalTitle {
    val match = MOVEMENT.find(title.trim()) ?: return ClassicalTitle(null, title, null)
    val (head, movement) = match.destructured
    val colon = head.indexOf(": ")
    return if (colon > 0) ClassicalTitle(head.take(colon), head.substring(colon + 2), movement)
    else ClassicalTitle(null, head, movement)
}
