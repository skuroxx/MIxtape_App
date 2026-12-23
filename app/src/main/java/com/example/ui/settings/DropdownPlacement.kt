package com.example.ui.settings

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize

/**
 * Where a dropdown panel goes, as plain geometry (pixels, window coordinates) so it can be tested without a screen.
 *
 * The panel hangs just under the selector it belongs to, lined up with the selector's right edge (or its left edge when
 * [alignRight] is false). It flips above the selector when there is not enough room below and more room above, and it
 * is always pulled back inside the window, clear of the status and navigation bars by [margin].
 */
internal fun computeMenuOffset(
    anchor: IntRect,
    window: IntSize,
    content: IntSize,
    alignRight: Boolean,
    margin: Int,
    gap: Int,
    topInset: Int,
    bottomInset: Int
): IntOffset {
    val minX = margin
    val maxX = (window.width - content.width - margin).coerceAtLeast(minX)
    val x = (if (alignRight) anchor.right - content.width else anchor.left).coerceIn(minX, maxX)

    val usableTop = topInset + margin
    val usableBottom = window.height - bottomInset - margin
    val roomBelow = usableBottom - (anchor.bottom + gap)
    val roomAbove = (anchor.top - gap) - usableTop
    val openBelow = content.height <= roomBelow || roomBelow >= roomAbove
    val rawY = if (openBelow) anchor.bottom + gap else anchor.top - gap - content.height
    val maxY = (usableBottom - content.height).coerceAtLeast(usableTop)
    return IntOffset(x, rawY.coerceIn(usableTop, maxY))
}

/**
 * The tallest the panel may be, in px: the room on the roomier side of the selector (so the panel never has to cover the
 * selector itself), capped at [capPx]. Never below [floorPx] so a selector at the very edge still gets a usable list.
 */
internal fun menuMaxHeightPx(
    anchorTop: Int,
    anchorBottom: Int,
    windowHeight: Int,
    topInset: Int,
    bottomInset: Int,
    margin: Int,
    gap: Int,
    capPx: Int,
    floorPx: Int
): Int {
    val below = windowHeight - bottomInset - margin - (anchorBottom + gap)
    val above = (anchorTop - gap) - (topInset + margin)
    return maxOf(below, above).coerceIn(floorPx, capPx.coerceAtLeast(floorPx))
}
