package com.example.audio

/** No real music stream is this small; a value like 4 kbps means a broken or placeholder stream. 0 = unknown. */
internal fun isImplausibleBitrate(bitrateBps: Int): Boolean = bitrateBps in 1 until 24_000
