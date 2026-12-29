package com.example.lyrics.card

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.example.R
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Share card content mode: full lyric quote or song-only showcase (no video card). */
enum class CardMode(val label: String) {
    SONG("Song"),
    LYRICS("Lyrics")
}

/** Font personalities for share cards: classic, wide, narrow, slanted, classy editorial, playful, music poster, and cassette retro. */
enum class CardFont(val label: String) {
    CLASSIC("Classic"),
    WIDE("Wide"),
    NARROW("Narrow"),
    SLANTED("Slanted"),
    CLASSY("Classy"),
    FUN("Fun"),
    MUSIC("Music"),
    RETRO("Retro")
}

/** Horizontal text alignment for card lyrics & song metadata. */
enum class CardAlign(val label: String) {
    LEFT("Left"),
    CENTER("Center"),
    RIGHT("Right")
}

/** Background treatment behind the card. */
enum class CardBgStyle(val label: String) {
    COVER_BLUR("Blur"),
    COVER_ART("Cover"),
    MONO("Mono"),
    WARM("Vinyl"),
    CUSTOM_PHOTO("Photo"),
    SOLID("Color")
}

/** Subtle decorative badge accent on the card. */
enum class CardSticker(val label: String, val badgeText: String) {
    NONE("None", ""),
    NOTE("Note", "♪"),
    WAVES("Bars", "ılılı"),
    VINYL("Disc", "◎"),
    SPARKLE("Spark", "✦")
}

/** Visual templates for the lyrics card. */
enum class CardStyle(val label: String) {
    /** Blurred artwork backdrop, white lyrics (the original look). */
    CLASSIC("Classic"),
    /** Deep dark colour wash from the cover, no blurred artwork. */
    MIDNIGHT("Midnight"),
    /** Light paper-like card with dark lyrics. */
    PAPER("Paper"),
    /** Full-bleed artwork, song line and progress, big glowing lyrics in a glass box. */
    GLASS("Glass"),
    /** A centred card: the lyric quote above the cover, title and artist. */
    QUOTE("Quote"),
    /** Soft flowing colours from the cover, song on top, big lyrics, Mixtape mark below. */
    FLUID("Fluid"),
    /** A small card on a colour wash, like a lyric shared to a story from a music app. */
    STORY_CARD("Sticker")
}

/** Output size of the lyrics card. [STORY] is 9:16 with extra safe space for Instagram's top and bottom UI. */
enum class CardFormat(val label: String, val width: Int, val height: Int) {
    POST("Post", 1080, 1350),
    STORY("Story", 1080, 1920)
}

object LyricsCardRenderer {

    const val WIDTH = 1080
    const val HEIGHT = 1350

    /**
     * @param bgColor      flat colour for the backdrop (vertical gradient of that colour); null = built from the cover
     * @param headerOnTop  true: cover + title + artist at the top and the Mixtape tag at the bottom (default);
     *                     false: the frosted bar at the bottom
     * @param centered     centre the lyric lines instead of left aligning them
     * @param textScale    scales the biggest lyric size (0.75 small, 1 medium, 1.15 large)
     */
    fun render(
        context: Context,
        lyricLines: List<String>,
        title: String,
        artist: String,
        art: Bitmap?,
        accentColor: Int,
        style: CardStyle = CardStyle.CLASSIC,
        format: CardFormat = CardFormat.POST,
        bgColor: Int? = null,
        headerOnTop: Boolean = true,
        centered: Boolean = false,
        textScale: Float = 1f,
        mode: CardMode = CardMode.LYRICS,
        font: CardFont = CardFont.CLASSIC,
        align: CardAlign = if (centered) CardAlign.CENTER else CardAlign.LEFT,
        bgStyle: CardBgStyle = if (bgColor != null) CardBgStyle.SOLID else CardBgStyle.COVER_BLUR,
        customBgBitmap: Bitmap? = null,
        uppercase: Boolean = false,
        sticker: CardSticker = CardSticker.NONE,
        positionMs: Long = 0L,
        durationMs: Long = 0L,
        /** When set, the lyric rows are drawn as a karaoke fill at this moment (video frames and the animated preview). */
        karaoke: KaraokeFrame? = null,
        /** Output scale: all drawing stays in the 1080 wide design space, only the bitmap is smaller (previews). */
        outScale: Float = 1f,
        /** A bitmap of the right size to draw into instead of allocating one per frame (video export). */
        reuse: Bitmap? = null,
        /** Optional user-selected lyrics text colour (ARGB). Null = template default (white on dark, dark on paper). */
        textColor: Int? = null,
        /** Whether the song is in Liked: the quote card shows a filled heart, otherwise an outline. */
        liked: Boolean = false,
        explicit: Boolean = false
    ): Bitmap {
        val w = format.width.toFloat()
        val h = format.height.toFloat()
        val story = format == CardFormat.STORY
        val bw = (format.width * outScale).roundToInt().coerceAtLeast(1)
        val bh = (format.height * outScale).roundToInt().coerceAtLeast(1)
        val bitmap = reuse?.takeIf { it.isMutable && !it.isRecycled && it.width == bw && it.height == bh }
            ?.also { it.eraseColor(Color.TRANSPARENT) }
            ?: Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        if (outScale != 1f) canvas.scale(outScale, outScale)

        val boldFace = typefaceForCard(context, font, bold = true)
        val semiFace = typefaceForCard(context, font, bold = false)
        val mediumFace = typeface(context, 500)

        if (mode == CardMode.LYRICS && (style == CardStyle.FLUID || style == CardStyle.STORY_CARD)) {
            val text = lyricLines.map { it.trim() }.filter { it.isNotEmpty() }
            val song = title.ifBlank { "Unknown Title" }
            val singer = artist.ifBlank { "Unknown Artist" }
            if (style == CardStyle.FLUID) {
                drawFluid(context, canvas, w, h, art, accentColor, text, song, singer, boldFace, mediumFace, textScale, karaoke, textColor)
            } else {
                drawSticker(context, canvas, w, h, art, accentColor, text, song, singer, boldFace, mediumFace, textScale, karaoke, textColor)
            }
            return bitmap
        }

        if (mode == CardMode.LYRICS && (style == CardStyle.GLASS || style == CardStyle.QUOTE)) {
            val text = lyricLines.map { it.trim() }.filter { it.isNotEmpty() }
            val song = title.ifBlank { "Unknown Title" }
            val singer = artist.ifBlank { "Unknown Artist" }
            if (style == CardStyle.GLASS) {
                drawGlass(context, canvas, w, h, format, art, accentColor, text, song, singer, boldFace, mediumFace, textScale, positionMs, durationMs, karaoke, textColor)
            } else {
                drawQuote(context, canvas, w, h, art, accentColor, text, song, singer, boldFace, mediumFace, textScale, karaoke, textColor, liked, explicit)
            }
            return bitmap
        }

        // 1. Backdrop -------------------------------------------------------------------------------------
        val flat = bgStyle == CardBgStyle.SOLID && bgColor != null
        val (p1, p2, p3) = palette(art, accentColor)
        val (c1, c2, c3) = when {
            flat -> Triple(bgColor!!, darken(bgColor, 0.88f), darken(bgColor, 0.72f))
            bgStyle == CardBgStyle.WARM -> Triple(Color.rgb(66, 44, 30), Color.rgb(38, 25, 18), Color.rgb(16, 11, 8))
            style != CardStyle.MIDNIGHT && style != CardStyle.PAPER -> Triple(p1, p2, p3)
            style == CardStyle.MIDNIGHT -> Triple(darken(p2, 0.55f), darken(p2, 0.3f), Color.rgb(6, 7, 10))
            else -> Triple(blend(p1, Color.WHITE, 0.9f), blend(p2, Color.WHITE, 0.82f), blend(p3.takeIf { it != Color.BLACK } ?: p2, Color.WHITE, 0.74f))
        }
        val paper = if (flat) isLight(bgColor!!) else style == CardStyle.PAPER
        val defaultLyricColor = if (paper) Color.rgb(20, 20, 24) else Color.WHITE
        val lyricColor = textColor ?: defaultLyricColor
        val metaColor = defaultLyricColor
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(c1, c2, c3),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val sourcePhoto = if (bgStyle == CardBgStyle.CUSTOM_PHOTO && customBgBitmap != null) customBgBitmap else art
        if (sourcePhoto != null && !flat) {
            val side = max(w, h) * 1.18f
            val dst = RectF((w - side) / 2f, (h - side) / 2f - 40f, (w + side) / 2f, (h + side) / 2f - 40f)
            when (bgStyle) {
                CardBgStyle.COVER_BLUR, CardBgStyle.WARM -> {
                    val blurred = blurredCopy(sourcePhoto)
                    val cm = ColorMatrix().apply { setSaturation(if (bgStyle == CardBgStyle.WARM) 0.9f else 1.45f) }
                    val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        alpha = (255 * if (bgStyle == CardBgStyle.WARM) 0.58f else 0.76f).toInt()
                        colorFilter = ColorMatrixColorFilter(cm)
                    }
                    canvas.drawBitmap(blurred, null, dst, artPaint)
                    blurred.recycle()
                }
                CardBgStyle.COVER_ART, CardBgStyle.CUSTOM_PHOTO -> {
                    val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        alpha = (255 * 0.82f).toInt()
                    }
                    canvas.drawBitmap(sourcePhoto, centerCrop(sourcePhoto), dst, artPaint)
                }
                CardBgStyle.MONO -> {
                    val cm = ColorMatrix().apply { setSaturation(0f) }
                    val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        alpha = (255 * 0.78f).toInt()
                        colorFilter = ColorMatrixColorFilter(cm)
                    }
                    canvas.drawBitmap(sourcePhoto, centerCrop(sourcePhoto), dst, artPaint)
                }
                CardBgStyle.SOLID -> Unit
            }
        }

        val shadeAlphaTop = when (bgStyle) {
            CardBgStyle.COVER_ART, CardBgStyle.MONO, CardBgStyle.CUSTOM_PHOTO -> 72
            else -> 28
        }
        val shadeAlphaMid = when (bgStyle) {
            CardBgStyle.COVER_ART, CardBgStyle.MONO, CardBgStyle.CUSTOM_PHOTO -> 125
            else -> 78
        }
        val shadePaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(Color.argb(shadeAlphaTop, 0, 0, 0), Color.argb(shadeAlphaMid, 0, 0, 0), Color.argb(232, 0, 0, 0)),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        if (!paper && !flat) canvas.drawRect(0f, 0f, w, h, shadePaint)

        // 2. Layout regions & fonts -----------------------------------------------------------------------
        val padX = 80f
        val maxTextW = w - padX * 2f
        val topPad = if (story) 280f else 150f             // story: stay clear of Instagram's profile header
        val artSize = if (headerOnTop) 132f else 144f
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = semiFace
            textSize = if (headerOnTop) 44f else 46f
            color = metaColor
            applyFontStylings(font)
        }
        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = semiFace
            textSize = if (headerOnTop) 36f else 34f
            color = if (paper) Color.argb(165, 20, 20, 24) else Color.argb(175, 255, 255, 255)
        }
        val artistName = firstArtist(artist).ifBlank { "Unknown Artist" }


        if (mode == CardMode.SONG) {
            // Song-only card showcase: big square album artwork, title + artist below, Mixtape footer.
            val songCoverSize = min(w * 0.74f, h * (if (story) 0.42f else 0.54f))
            val coverLeft = (w - songCoverSize) / 2f
            val coverTop = if (story) h * 0.20f else h * 0.14f
            val coverRect = RectF(coverLeft, coverTop, coverLeft + songCoverSize, coverTop + songCoverSize)
            drawCover(canvas, art, coverRect)

            val metaPaintAlign = when (align) {
                CardAlign.LEFT -> Paint.Align.LEFT
                CardAlign.CENTER -> Paint.Align.CENTER
                CardAlign.RIGHT -> Paint.Align.RIGHT
            }
            val metaAnchorX = when (align) {
                CardAlign.LEFT -> coverLeft
                CardAlign.CENTER -> w / 2f
                CardAlign.RIGHT -> coverLeft + songCoverSize
            }
            titlePaint.textSize = 54f
            titlePaint.textAlign = metaPaintAlign
            artistPaint.textSize = 38f
            artistPaint.textAlign = metaPaintAlign
            val displayTitle = if (uppercase) title.uppercase(Locale.getDefault()) else title
            val titleBaseline = coverRect.bottom + 92f
            canvas.drawText(fit(displayTitle.ifBlank { "Unknown Title" }, titlePaint, songCoverSize), metaAnchorX, titleBaseline, titlePaint)
            val subText = if (sticker != CardSticker.NONE) "${sticker.badgeText}  $artistName" else artistName
            canvas.drawText(fit(subText, artistPaint, songCoverSize), metaAnchorX, titleBaseline + 56f, artistPaint)

            val footY = h - (if (story) 300f else 110f)
            drawBrand(context, canvas, coverLeft, footY, 56f, color = metaColor, alpha = 235)
            return bitmap
        }

        val topLimit: Float
        val bottomLimit: Float
        val barH = 190f
        val barY = h - barH - (if (story) 260f else 70f)   // story: stay clear of Instagram's reply bar
        if (headerOnTop) {
            topLimit = topPad + artSize + 80f
            bottomLimit = h - (if (story) 330f else 190f)
        } else {
            topLimit = topPad
            bottomLimit = barY - 70f
        }
        val availH = bottomLimit - topLimit

        // 3. Lyrics ---------------------------------------------------------------------------------------
        val lyricPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lyricColor
            typeface = boldFace
            applyFontStylings(font)
            textAlign = when (align) {
                CardAlign.LEFT -> Paint.Align.LEFT
                CardAlign.CENTER -> Paint.Align.CENTER
                CardAlign.RIGHT -> Paint.Align.RIGHT
            }
            if (!paper) setShadowLayer(18f, 0f, 0f, Color.argb(72, 0, 0, 0))
        }
        val text = lyricLines.map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { if (uppercase) it.uppercase(Locale.getDefault()) else it }
        var size = 94f * textScale
        var groups: List<List<String>> = emptyList()
        while (size >= 36f) {
            lyricPaint.textSize = size
            // one group per lyric line, so a wrapped line stays tight and separate lines get a visible gap
            groups = text.map { wrap(it, lyricPaint, maxTextW) }
            if (blockHeight(groups, size) <= availH) break
            size -= 2f
        }
        lyricPaint.textSize = max(size, 36f)
        val lineH = lyricPaint.textSize * LINE_HEIGHT
        val gap = lyricPaint.textSize * LINE_GAP
        val totalH = blockHeight(groups, lyricPaint.textSize)
        var y = topLimit + max(0f, (availH - totalH) / 2f)
        val ascent = -lyricPaint.fontMetrics.ascent
        val leading = (lineH - (lyricPaint.fontMetrics.descent - lyricPaint.fontMetrics.ascent)) / 2f
        val textX = when (align) {
            CardAlign.LEFT -> padX
            CardAlign.CENTER -> w / 2f
            CardAlign.RIGHT -> w - padX
        }
        groups.forEachIndexed { index, lines ->
            if (index > 0) y += gap
            var rowStart = 0
            lines.forEach { line ->
                drawLyricRow(canvas, line, rowStart, textX, y + leading + ascent, lyricPaint, index, karaoke)
                rowStart += line.length + 1
                y += lineH
            }
        }

        if (headerOnTop) {
            // 4a. Header: cover, title, artist
            val artRect = RectF(padX, topPad, padX + artSize, topPad + artSize)
            drawCover(canvas, art, artRect)
            val metaX = artRect.right + 30f
            val maxMetaW = w - padX - metaX
            val midY = artRect.centerY()
            val metaSub = if (sticker != CardSticker.NONE) "${sticker.badgeText}  $artistName" else artistName
            canvas.drawText(fit(title.ifBlank { "Unknown Title" }, titlePaint, maxMetaW), metaX, midY - 6f, titlePaint)
            canvas.drawText(fit(metaSub, artistPaint, maxMetaW), metaX, midY + 48f, artistPaint)

            // 4b. Footer: app logo + name
            val footY = h - (if (story) 300f else 110f)
            drawBrand(context, canvas, padX, footY, 58f, color = metaColor, alpha = 235)
        } else {
            // 4. Frosted bar at the bottom
            val barX = padX - 16f
            val barW = w - barX * 2f
            val barRect = RectF(barX, barY, barX + barW, barY + barH)
            canvas.drawRoundRect(barRect, 54f, 54f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (paper) Color.argb(26, 0, 0, 0) else Color.argb(38, 255, 255, 255)
            })
            canvas.drawRoundRect(barRect, 54f, 54f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.style = Paint.Style.STROKE
                strokeWidth = 2.5f
                color = if (paper) Color.argb(60, 0, 0, 0) else Color.argb(87, 255, 255, 255)
            })

            val artX = barX + 36f
            val artY = barY + (barH - artSize) / 2f
            drawCover(canvas, art, RectF(artX, artY, artX + artSize, artY + artSize))

            val brandH = 44f
            val tagW = brandH * BRAND_ASPECT
            val metaX = artX + artSize + 34f
            val maxMetaW = barX + barW - 40f - tagW - 30f - metaX
            val midY = barY + barH / 2f
            val metaSub = if (sticker != CardSticker.NONE) {
                "${sticker.badgeText}  ${artistName.uppercase(Locale.getDefault())}"
            } else {
                artistName.uppercase(Locale.getDefault())
            }
            canvas.drawText(fit(title.ifBlank { "Unknown Title" }, titlePaint, maxMetaW), metaX, midY - 8f, titlePaint)
            canvas.drawText(fit(metaSub, artistPaint, maxMetaW), metaX, midY + 46f, artistPaint)
            drawBrand(context, canvas, barX + barW - 40f, midY, brandH, color = metaColor, alpha = 235, anchorRight = true)
        }

        return bitmap
    }

    private fun Paint.applyFontStylings(font: CardFont) {
        when (font) {
            CardFont.CLASSIC -> {
                letterSpacing = -0.02f
                textScaleX = 1f
                textSkewX = 0f
            }
            CardFont.WIDE -> {
                letterSpacing = 0.06f
                textScaleX = 1.08f
                textSkewX = 0f
            }
            CardFont.NARROW -> {
                letterSpacing = -0.04f
                textScaleX = 0.78f
                textSkewX = 0f
            }
            CardFont.SLANTED -> {
                letterSpacing = -0.01f
                textScaleX = 1f
                textSkewX = -0.22f
            }
            CardFont.CLASSY -> {
                letterSpacing = 0.01f
                textScaleX = 1f
                textSkewX = 0f
            }
            CardFont.FUN -> {
                letterSpacing = 0.02f
                textScaleX = 1.03f
                textSkewX = -0.05f
            }
            CardFont.MUSIC -> {
                letterSpacing = -0.03f
                textScaleX = 1.04f
                textSkewX = 0f
            }
            CardFont.RETRO -> {
                letterSpacing = 0.0f
                textScaleX = 0.94f
                textSkewX = 0f
            }
        }
    }

    private fun typefaceForCard(context: Context, font: CardFont, bold: Boolean): Typeface {
        val outfit = runCatching {
            ResourcesCompat.getFont(context, if (bold) R.font.outfit_extrabold else R.font.outfit_semibold)
        }.getOrNull()
        // Serif and mono are styles the person picks on purpose; every other card style uses the app font.
        if (outfit != null && font != CardFont.CLASSY && font != CardFont.RETRO && font != CardFont.SLANTED) return outfit
        val base = when (font) {
            CardFont.CLASSY -> Typeface.SERIF
            CardFont.RETRO -> Typeface.MONOSPACE
            else -> outfit ?: Typeface.SANS_SERIF
        }
        val weight = if (bold) 800 else 600
        return if (Build.VERSION.SDK_INT >= 28) {
            Typeface.create(base, weight, font == CardFont.SLANTED)
        } else {
            Typeface.create(
                base,
                when {
                    font == CardFont.SLANTED && bold -> Typeface.BOLD_ITALIC
                    bold -> Typeface.BOLD
                    else -> Typeface.NORMAL
                }
            )
        }
    }

    private fun textPaint(face: Typeface, size: Float, argb: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = face
        textSize = size
        color = argb
    }

    /** Largest size that lets every lyric line fit in the given box. */
    private fun fitLyrics(lines: List<String>, paint: Paint, start: Float, width: Float, height: Float): List<List<String>> {
        var size = start
        while (true) {
            paint.textSize = size
            val groups = lines.map { wrap(it, paint, width) }
            if (blockHeight(groups, size) <= height || size <= 30f) return groups
            size -= 2f
        }
    }

    private fun drawLyrics(
        canvas: Canvas, groups: List<List<String>>, paint: Paint, x: Float, top: Float, karaoke: KaraokeFrame? = null
    ) {
        val size = paint.textSize
        var y = top
        groups.forEachIndexed { index, lines ->
            var rowStart = 0
            lines.forEach { line ->
                drawLyricRow(canvas, line, rowStart, x, y + size, paint, index, karaoke)
                rowStart += line.length + 1
                y += size * LINE_HEIGHT
            }
            y += size * LINE_GAP
        }
    }

    private fun clock(ms: Long): String = String.format(Locale.US, "%d:%02d", ms / 60000, ms / 1000 % 60)

    private fun drawGlass(
        context: Context, canvas: Canvas, w: Float, h: Float, format: CardFormat, art: Bitmap?, accent: Int,
        lines: List<String>, title: String, artist: String, bold: Typeface, medium: Typeface,
        textScale: Float, positionMs: Long, durationMs: Long, karaoke: KaraokeFrame?,
        textColor: Int? = null
    ) {
        val story = format == CardFormat.STORY
        val base = darken(palette(art, accent).second, 0.22f)
        canvas.drawColor(base)
        val artH = h * 0.62f
        if (art != null) {
            // centre crop into the top of the card, then melt it into the dark base
            val scale = max(w / art.width, artH / art.height)
            val dw = art.width * scale
            val dh = art.height * scale
            canvas.save()
            canvas.clipRect(0f, 0f, w, artH)
            canvas.drawBitmap(art, null, RectF((w - dw) / 2f, (artH - dh) / 2f, (w + dw) / 2f, (artH + dh) / 2f), Paint(Paint.FILTER_BITMAP_FLAG))
            canvas.restore()
            val clear = base and 0x00FFFFFF
            canvas.drawRect(0f, artH * 0.55f, w, artH + 1f, Paint().apply {
                shader = LinearGradient(0f, artH * 0.55f, 0f, artH, clear, base, Shader.TileMode.CLAMP)
            })
        }
        val pad = 112f
        val titleY = if (story) h * 0.515f else h * 0.47f
        val pill = RectF(w - pad - 290f, titleY - 44f, w - pad, titleY + 44f)
        val titlePaint = textPaint(bold, 46f, Color.WHITE)
        val artistPaint = textPaint(medium, 40f, Color.argb(165, 255, 255, 255))
        val metaW = pill.left - pad - 30f
        canvas.drawText(fit(title.uppercase(Locale.getDefault()), titlePaint, metaW), pad, titleY, titlePaint)
        canvas.drawText(fit(artist, artistPaint, metaW), pad, titleY + 54f, artistPaint)
        canvas.drawRoundRect(pill, pill.height() / 2f, pill.height() / 2f, textPaint(medium, 1f, Color.argb(36, 255, 255, 255)))
        // the Mixtape mark and name, centred in the pill
        val nameP = textPaint(medium, 36f, Color.WHITE)
        val markW = 48f
        val bx = pill.centerX() - (markW + 14f + nameP.measureText("Mixtape")) / 2f
        drawMark(context, canvas, bx, pill.centerY(), markW)
        canvas.drawText("Mixtape", bx + markW + 14f, pill.centerY() + 13f, nameP)

        var boxTop = titleY + 110f
        if (durationMs > 0) {
            val barY = titleY + 92f
            val played = (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
            val track = textPaint(medium, 26f, Color.argb(45, 255, 255, 255))
            canvas.drawRoundRect(RectF(pad, barY, w - pad, barY + 16f), 8f, 8f, track)
            track.color = Color.argb(150, 255, 255, 255)
            canvas.drawRoundRect(RectF(pad, barY, pad + (w - pad * 2f) * played, barY + 16f), 8f, 8f, track)
            canvas.drawText(clock(positionMs), pad, barY + 54f, track)
            track.textAlign = Paint.Align.RIGHT
            canvas.drawText("-" + clock((durationMs - positionMs).coerceAtLeast(0L)), w - pad, barY + 54f, track)
            boxTop = barY + 82f
        }

        val inner = 40f
        val boxLeft = pad - 24f
        val maxBottom = h - (if (story) 270f else 60f)
        val resolvedLyricColor = textColor ?: Color.WHITE
        val glowColor = Color.argb(130, Color.red(resolvedLyricColor), Color.green(resolvedLyricColor), Color.blue(resolvedLyricColor))
        val lyric = textPaint(bold, 64f, resolvedLyricColor).apply { setShadowLayer(26f, 0f, 0f, glowColor) }
        val groups = fitLyrics(
            lines.map { it.uppercase(Locale.getDefault()) }, lyric, 68f * textScale,
            w - (boxLeft + inner) * 2f, maxBottom - boxTop - inner * 2f
        )
        val boxH = blockHeight(groups, lyric.textSize) + inner * 2f
        val box = RectF(boxLeft, boxTop, w - boxLeft, boxTop + boxH)
        canvas.drawRoundRect(box, 54f, 54f, textPaint(medium, 1f, Color.argb(70, 0, 0, 0)))
        canvas.drawRoundRect(box, 54f, 54f, textPaint(medium, 1f, Color.argb(38, 255, 255, 255)).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
        })
        drawLyrics(canvas, groups, lyric, boxLeft + inner, boxTop + inner, karaoke)
    }

    /** The Mixtape note mark (vector), left edge at [x], centred on [cy]. */
    private fun drawMark(context: Context, canvas: Canvas, x: Float, cy: Float, size: Float) {
        val d = ContextCompat.getDrawable(context, R.drawable.ic_mixtape_mark_white)?.mutate() ?: return
        val height = if (d.intrinsicWidth > 0) size * d.intrinsicHeight / d.intrinsicWidth else size
        d.setBounds(x.roundToInt(), (cy - height / 2f).roundToInt(), (x + size).roundToInt(), (cy + height / 2f).roundToInt())
        d.draw(canvas)
    }

    private fun drawFluid(
        context: Context, canvas: Canvas, w: Float, h: Float, art: Bitmap?, accent: Int,
        lines: List<String>, title: String, artist: String, bold: Typeface, medium: Typeface,
        textScale: Float, karaoke: KaraokeFrame?, textColor: Int? = null
    ) {
        val (c1, c2, c3) = palette(art, accent)
        canvas.drawColor(darken(c2, 0.35f))
        // soft colour pools, fixed in place so the video backdrop never moves
        fun pool(x: Float, y: Float, r: Float, color: Int) {
            canvas.drawCircle(x, y, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(x, y, r, color, color and 0x00FFFFFF, Shader.TileMode.CLAMP)
            })
        }
        pool(w * 0.15f, h * 0.02f, w * 0.85f, c1)
        pool(w * 0.95f, h * 0.18f, w * 0.75f, c2)
        pool(0f, h * 0.42f, w * 0.65f, c3)
        canvas.drawRect(0f, 0f, w, h, Paint().apply {
            shader = LinearGradient(0f, h * 0.2f, 0f, h, Color.TRANSPARENT, Color.argb(235, 0, 0, 0), Shader.TileMode.CLAMP)
        })
        val pad = 80f
        val top = if (h > 1500f) 260f else 150f
        drawCover(canvas, art, RectF(pad, top, pad + 132f, top + 132f))
        val titlePaint = textPaint(bold, 44f, Color.WHITE)
        val artistPaint = textPaint(medium, 36f, Color.argb(175, 255, 255, 255))
        val metaX = pad + 162f
        canvas.drawText(fit(title, titlePaint, w - pad - metaX), metaX, top + 60f, titlePaint)
        canvas.drawText(fit(artist, artistPaint, w - pad - metaX), metaX, top + 114f, artistPaint)
        val footY = h - (if (h > 1500f) 300f else 110f)
        val lyric = textPaint(bold, 88f, textColor ?: Color.WHITE)
        val areaTop = top + 200f
        val areaH = footY - 90f - areaTop
        val groups = fitLyrics(lines, lyric, 88f * textScale, w - pad * 2f, areaH)
        val y = areaTop + ((areaH - blockHeight(groups, lyric.textSize)) / 2f).coerceAtLeast(0f)
        drawLyrics(canvas, groups, lyric, pad, y, karaoke)
        drawMark(context, canvas, pad, footY, 64f)
        canvas.drawText("Mixtape", pad + 86f, footY + 14f, textPaint(medium, 40f, Color.WHITE))
    }

    private fun drawSticker(
        context: Context, canvas: Canvas, w: Float, h: Float, art: Bitmap?, accent: Int,
        lines: List<String>, title: String, artist: String, bold: Typeface, medium: Typeface,
        textScale: Float, karaoke: KaraokeFrame?, textColor: Int? = null
    ) {
        val (c1, c2, c3) = palette(art, accent)
        canvas.drawRect(0f, 0f, w, h, Paint().apply {
            shader = LinearGradient(0f, 0f, w, h, intArrayOf(darken(c1, 0.75f), c2, darken(c3, 0.4f)), null, Shader.TileMode.CLAMP)
        })
        val left = w * 0.14f
        val inner = 44f
        val textW = w - (left + inner) * 2f
        val cover = 164f
        val lyric = textPaint(bold, 60f, textColor ?: Color.WHITE)
        val groups = fitLyrics(lines, lyric, 60f * textScale, textW, h * 0.42f)
        val lyricH = blockHeight(groups, lyric.textSize)
        val cardH = inner + lyricH + 36f + cover + inner
        val top = (h - cardH) / 2f
        canvas.drawRoundRect(RectF(left, top, w - left, top + cardH), 44f, 44f, textPaint(medium, 1f, Color.argb(105, 0, 0, 0)))
        drawLyrics(canvas, groups, lyric, left + inner, top + inner, karaoke)
        val coverTop = top + inner + lyricH + 36f
        drawCover(canvas, art, RectF(left + inner, coverTop, left + inner + cover, coverTop + cover))
        val x = left + inner + cover + 28f
        val metaW = w - left - inner - x
        val titlePaint = textPaint(bold, 36f, Color.WHITE)
        val artistPaint = textPaint(medium, 32f, Color.argb(200, 255, 255, 255))
        canvas.drawText(fit(title, titlePaint, metaW), x, coverTop + 46f, titlePaint)
        canvas.drawText(fit(artist, artistPaint, metaW), x, coverTop + 94f, artistPaint)
        drawMark(context, canvas, x, coverTop + 139f, 34f)
        canvas.drawText("Mixtape", x + 46f, coverTop + 150f, textPaint(medium, 30f, Color.WHITE))
    }

    private fun drawQuote(
        context: Context, canvas: Canvas, w: Float, h: Float, art: Bitmap?, accent: Int,
        lines: List<String>, title: String, artist: String, bold: Typeface, medium: Typeface, textScale: Float,
        karaoke: KaraokeFrame?, textColor: Int? = null, liked: Boolean = false, explicit: Boolean = false
    ) {
        val (c1, c2, c3) = palette(art, accent)
        canvas.drawRect(0f, 0f, w, h, Paint().apply {
            shader = LinearGradient(0f, 0f, w, h, intArrayOf(darken(c2, 0.7f), c1, darken(c3, 0.45f)), null, Shader.TileMode.CLAMP)
        })
        // fluid colour pools over the gradient; fixed positions, so the video backdrop stays still
        fun pool(x: Float, y: Float, r: Float, color: Int) {
            canvas.drawCircle(x, y, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(x, y, r, color, color and 0x00FFFFFF, Shader.TileMode.CLAMP)
            })
        }
        pool(w * 0.10f, h * 0.12f, w * 0.80f, c2)
        pool(w * 0.95f, h * 0.30f, w * 0.70f, c1)
        pool(w * 0.20f, h * 0.88f, w * 0.75f, c3)
        pool(w * 0.90f, h * 0.82f, w * 0.60f, darken(c2, 0.8f))
        // a light shade keeps white text readable over bright covers
        canvas.drawColor(Color.argb(105, 0, 0, 0))

        // No panel: song header (cover, title, artist, heart, more) with the lyric large underneath, centred as one block
        val left = 100f
        val right = w - left
        val cover = 176f
        val gap = 64f
        val lyric = textPaint(bold, 86f, textColor ?: Color.WHITE)
        val groups = fitLyrics(lines, lyric, 86f * textScale, right - left, h * 0.56f)
        val lyricH = blockHeight(groups, lyric.textSize)
        val top = (h - (cover + gap + lyricH)) / 2f
        // Same rounded panel as the Sticker card
        canvas.drawRoundRect(RectF(left - 44f, top - 56f, right + 44f, top + cover + gap + lyricH + 56f), 44f, 44f,
            textPaint(medium, 1f, Color.argb(105, 0, 0, 0)))
        drawCover(canvas, art, RectF(left, top, left + cover, top + cover))

        val midY = top + cover / 2f
        val dot = textPaint(medium, 1f, Color.WHITE)
        for (i in 0..2) canvas.drawCircle(right - 6f - i * 21f, midY - 26f, 6.5f, dot)
        val heart = 60f
        val heartLeft = right - 54f - 40f - heart
        drawHeart(canvas, heartLeft, midY - 26f - heart * 0.46f, heart, liked, accent)

        val x = left + cover + 36f
        val metaW = heartLeft - 28f - x
        val titlePaint = textPaint(bold, 48f, Color.WHITE)
        val artistPaint = textPaint(medium, 42f, Color.argb(205, 255, 255, 255))
        val badge = 38f
        val shownTitle = fit(title, titlePaint, metaW - if (explicit) badge + 16f else 0f)
        canvas.drawText(shownTitle, x, midY - 10f, titlePaint)
        if (explicit) {
            val bx = x + titlePaint.measureText(shownTitle) + 16f
            canvas.drawRoundRect(RectF(bx, midY - 45f, bx + badge, midY - 45f + badge), 7f, 7f, textPaint(medium, 1f, Color.argb(225, 255, 255, 255)))
            val e = textPaint(bold, 26f, Color.argb(230, 0, 0, 0)).apply { textAlign = Paint.Align.CENTER }
            canvas.drawText("E", bx + badge / 2f, midY - 45f + badge / 2f + 9f, e)
        }
        canvas.drawText(fit(artist, artistPaint, metaW), x, midY + 50f, artistPaint)

        drawLyrics(canvas, groups, lyric, left, top + cover + gap, karaoke)
        drawBrand(context, canvas, left, h - (if (h > w * 1.5f) 300f else 90f), 44f, alpha = 200)
    }

    /** The app's like heart: filled in the song colour when [liked], a white outline when not. */
    private fun drawHeart(canvas: Canvas, left: Float, top: Float, size: Float, liked: Boolean, accent: Int) {
        // same outline as the Material "favorite" icon, on its 24 x 24 grid (the shape spans x 2..22, y 3..21.35)
        val path = Path().apply {
            moveTo(12f, 21.35f)
            lineTo(10.55f, 20.03f)
            cubicTo(5.4f, 15.36f, 2f, 12.28f, 2f, 8.5f)
            cubicTo(2f, 5.42f, 4.42f, 3f, 7.5f, 3f)
            cubicTo(9.24f, 3f, 10.91f, 3.81f, 12f, 5.09f)
            cubicTo(13.09f, 3.81f, 14.76f, 3f, 16.5f, 3f)
            cubicTo(19.58f, 3f, 22f, 5.42f, 22f, 8.5f)
            cubicTo(22f, 12.28f, 18.6f, 15.36f, 13.45f, 20.04f)
            close()
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (liked) blend(accent, Color.WHITE, 0.25f) else Color.WHITE
            style = if (liked) Paint.Style.FILL else Paint.Style.STROKE
            strokeWidth = 2f
            strokeJoin = Paint.Join.ROUND
        }
        canvas.save()
        canvas.translate(left, top)
        canvas.scale(size / 20f, size / 20f)
        canvas.translate(-2f, -3f)
        canvas.drawPath(path, paint)
        canvas.restore()
    }

    /**
     * Draws the white Mixtape lockup (note-M mark + wordmark, a vector) with its left edge at [x] (right edge when
     * [anchorRight]) and centred on [cy]. Returns the width drawn.
     */
    private fun drawBrand(
        context: Context, canvas: Canvas, x: Float, cy: Float, height: Float,
        color: Int = Color.WHITE, alpha: Int = 255, anchorRight: Boolean = false
    ): Float {
        val d = ContextCompat.getDrawable(context, R.drawable.ic_mixtape_logo_white)?.mutate() ?: return 0f
        val width = height * BRAND_ASPECT
        val left = if (anchorRight) x - width else x
        d.setTint(color or 0xFF000000.toInt())
        d.alpha = alpha.coerceIn(0, 255)
        d.setBounds(left.roundToInt(), (cy - height / 2f).roundToInt(), (left + width).roundToInt(), (cy + height / 2f).roundToInt())
        d.draw(canvas)
        return width
    }

    /**
     * One wrapped row of a lyric line. Without [karaoke] it is plain text; with it the row is dim and a bright, softly
     * feathered fill sweeps across it as the line is sung ([rowStart] = index of the row's first character in the line).
     */
    private fun drawLyricRow(
        canvas: Canvas, row: String, rowStart: Int, x: Float, baseline: Float, paint: Paint,
        lineIndex: Int, karaoke: KaraokeFrame?
    ) {
        if (karaoke == null || row.isEmpty()) {
            canvas.drawText(row, x, baseline, paint)
            return
        }
        val rgb = paint.color and 0x00FFFFFF
        val lit = 0xFF000000.toInt() or rgb
        val dim = Paint(paint).apply {
            color = (KARAOKE_DIM_ALPHA shl 24) or rgb
            clearShadowLayer()
        }
        canvas.drawText(row, x, baseline, dim)

        val sungInRow = (karaoke.sungChars(lineIndex) - rowStart).coerceIn(0f, row.length.toFloat())
        if (sungInRow <= 0f) return
        val size = paint.textSize
        val whole = sungInRow.toInt().coerceAtMost(row.length)
        var fillW = paint.measureText(row, 0, whole)
        if (whole < row.length) fillW += paint.measureText(row, whole, whole + 1) * (sungInRow - whole)
        val total = paint.measureText(row)
        val left = when (paint.textAlign) {
            Paint.Align.CENTER -> x - total / 2f
            Paint.Align.RIGHT -> x - total
            else -> x
        }
        val top = baseline - size * 1.3f
        val bottom = baseline + size * 0.6f
        if (sungInRow >= row.length) {
            canvas.drawText(row, x, baseline, Paint(paint).apply { color = lit })
            return
        }
        val feather = size * 0.5f
        // glow (the paint's shadow) only where the text is fully lit ...
        canvas.save()
        canvas.clipRect(left - 60f, top, left + fillW - feather, bottom)
        canvas.drawText(row, x, baseline, Paint(paint).apply { color = lit })
        canvas.restore()
        // ... and the feathered edge of the fill on top, without shadow
        val edge = Paint(paint).apply {
            clearShadowLayer()
            shader = LinearGradient(
                left, 0f, left + fillW + feather, 0f,
                intArrayOf(lit, lit, rgb), floatArrayOf(0f, fillW / (fillW + feather), 1f), Shader.TileMode.CLAMP
            )
        }
        canvas.drawText(row, x, baseline, edge)
    }

    /** 3 dp, as everywhere in the app: the card is drawn 1080 px wide, about 360 dp. */
    private const val COVER_RADIUS = 9f

    private fun drawCover(canvas: Canvas, art: Bitmap?, rect: RectF) {
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(rect, COVER_RADIUS, COVER_RADIUS, Path.Direction.CW) })
        if (art != null) {
            canvas.drawBitmap(art, centerCrop(art), rect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        } else {
            canvas.drawRect(rect, Paint().apply { color = Color.argb(31, 255, 255, 255) })
        }
        canvas.restore()
    }

    /** Perceived brightness above ~70%: the card then uses dark text. */
    fun isLight(color: Int): Boolean =
        (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f > 0.7f

    // ---------------------------------------------------------------------------------------------------------

    /** Width / height of the lockup vector (viewport 885 x 185). */
    private const val BRAND_ASPECT = 885f / 185f

    /** Alpha of lyrics that are not sung yet in the karaoke video. */
    private const val KARAOKE_DIM_ALPHA = 92
    /** Line height inside one (wrapped) lyric line. */
    private const val LINE_HEIGHT = 1.24f

    /** Extra space between two different lyric lines, as a fraction of the font size. */
    private const val LINE_GAP = 0.5f

    private fun blockHeight(groups: List<List<String>>, size: Float): Float {
        val lines = groups.sumOf { it.size }
        return lines * size * LINE_HEIGHT + (groups.size - 1).coerceAtLeast(0) * size * LINE_GAP
    }

    private fun firstArtist(raw: String): String =
        raw.split(Regex(",|&| feat\\.?| ft\\.?| x ", RegexOption.IGNORE_CASE)).firstOrNull()?.trim().orEmpty()

    private fun typeface(context: Context, weight: Int): Typeface {
        val base = runCatching { ResourcesCompat.getFont(context, R.font.outfit_regular) }.getOrNull()
            ?: Typeface.SANS_SERIF
        return if (Build.VERSION.SDK_INT >= 28) {
            Typeface.create(base, weight, false)
        } else {
            Typeface.create(base, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    /** Greedy word wrap, like the web card. */
    private fun wrap(text: String, paint: Paint, maxWidth: Float): List<String> {
        val out = ArrayList<String>()
        var line = ""
        text.split(" ").filter { it.isNotEmpty() }.forEach { word ->
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(candidate) > maxWidth && line.isNotEmpty()) {
                out += line
                line = word
            } else {
                line = candidate
            }
        }
        if (line.isNotEmpty()) out += line
        return out
    }

    private fun fit(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var t = text
        while (t.length > 1 && paint.measureText("$t…") > maxWidth) t = t.dropLast(1)
        return "$t…"
    }

    private fun centerCrop(src: Bitmap): Rect {
        val side = min(src.width, src.height)
        val left = (src.width - side) / 2
        val top = (src.height - side) / 2
        return Rect(left, top, left + side, top + side)
    }

    /** Top / middle / bottom colours of the backdrop, taken from the artwork (or from the accent colour). */
    private fun palette(art: Bitmap?, accent: Int): Triple<Int, Int, Int> {
        if (art == null) {
            return Triple(darken(accent, 0.55f), darken(accent, 0.32f), Color.rgb(11, 14, 20))
        }
        val small = Bitmap.createScaledBitmap(art, 3, 3, true)
        val top = averageOf(small.getPixel(0, 0), small.getPixel(1, 0), small.getPixel(2, 0))
        val mid = small.getPixel(1, 1)
        val bottom = averageOf(small.getPixel(0, 2), small.getPixel(1, 2), small.getPixel(2, 2))
        if (small !== art) small.recycle()
        return Triple(darken(top, 0.85f), darken(mid, 0.5f), darken(bottom, 0.12f))
    }

    private fun averageOf(vararg colors: Int): Int {
        var r = 0
        var g = 0
        var b = 0
        colors.forEach {
            r += Color.red(it)
            g += Color.green(it)
            b += Color.blue(it)
        }
        val n = colors.size
        return Color.rgb(r / n, g / n, b / n)
    }

    /** [color] mixed towards [other] by [t] (0 = color, 1 = other). */
    private fun blend(color: Int, other: Int, t: Float): Int = Color.rgb(
        (Color.red(color) + (Color.red(other) - Color.red(color)) * t).toInt().coerceIn(0, 255),
        (Color.green(color) + (Color.green(other) - Color.green(color)) * t).toInt().coerceIn(0, 255),
        (Color.blue(color) + (Color.blue(other) - Color.blue(color)) * t).toInt().coerceIn(0, 255)
    )

    private fun darken(color: Int, factor: Float): Int = Color.rgb(
        (Color.red(color) * factor).toInt().coerceIn(0, 255),
        (Color.green(color) * factor).toInt().coerceIn(0, 255),
        (Color.blue(color) * factor).toInt().coerceIn(0, 255)
    )

    /** Cheap, smooth blur: shrink to 48 px, box blur it a few times and let the caller scale it back up. */
    private fun blurredCopy(src: Bitmap): Bitmap {
        val n = 48
        val small = Bitmap.createScaledBitmap(src, n, n, true)
        val px = IntArray(n * n)
        small.getPixels(px, 0, n, 0, 0, n, n)
        if (small !== src) small.recycle()
        val tmp = IntArray(px.size)
        repeat(3) {
            boxBlurPass(px, tmp, n, n, 4, horizontal = true)
            boxBlurPass(tmp, px, n, n, 4, horizontal = false)
        }
        val out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, n, 0, 0, n, n)
        return out
    }

    private fun boxBlurPass(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        for (l in 0 until lines) {
            for (i in 0 until len) {
                var a = 0
                var r = 0
                var g = 0
                var b = 0
                var count = 0
                for (k in -radius..radius) {
                    val j = (i + k).coerceIn(0, len - 1)
                    val p = src[if (horizontal) l * w + j else j * w + l]
                    a += p ushr 24
                    r += (p shr 16) and 0xFF
                    g += (p shr 8) and 0xFF
                    b += p and 0xFF
                    count++
                }
                dst[if (horizontal) l * w + i else i * w + l] =
                    ((a / count) shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
            }
        }
    }
}
