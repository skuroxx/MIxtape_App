package com.example.data.model

/** A comma or ampersand between credited artists. ", The ..." stays together ("Tyler, The Creator"). */
private val ARTIST_SEPARATOR = Regex(",(?!\\s*The\\s)\\s*|\\s+&\\s+")

/** Names that contain a separator but are one act. */
private val SINGLE_ACTS = listOf("Earth, Wind & Fire", "Simon & Garfunkel", "Hall & Oates", "Mumford & Sons", "Chase & Status")

/**
 * How credited artists are SHOWN: "Kidwild & Eclipse" / "Kidwild, Eclipse" -> "Kidwild • Eclipse".
 * Display only: searching, matching and scrobbling keep the original string.
 */
fun displayArtists(raw: String): String {
    // called for every row on every redraw while scrolling: split each credit line only once
    cache[raw]?.let { return it }
    var text = raw
    SINGLE_ACTS.forEachIndexed { i, name -> text = text.replace(name, "\u0000$i\u0000", ignoreCase = true) }
    var out = text.split(ARTIST_SEPARATOR).filter { it.isNotBlank() }.joinToString(" \u2022 ")
    SINGLE_ACTS.forEachIndexed { i, name -> out = out.replace("\u0000$i\u0000", name) }
    if (cache.size > 2_000) cache.clear()
    cache[raw] = out
    return out
}

private val cache = java.util.concurrent.ConcurrentHashMap<String, String>()
