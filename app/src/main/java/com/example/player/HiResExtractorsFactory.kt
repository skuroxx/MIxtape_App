package com.example.player

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import com.example.playback.AiffMedia3Extractor
import com.example.playback.dsd.DsdMedia3Extractor

/** Adds DSF/DFF (decimated to PCM natively) and AIFF/AIFC ahead of Media3's stock extractors. */
@UnstableApi
class HiResExtractorsFactory(private val base: DefaultExtractorsFactory) : ExtractorsFactory {
    override fun createExtractors(): Array<Extractor> =
        arrayOf(DsdMedia3Extractor(), AiffMedia3Extractor(), *base.createExtractors())

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        arrayOf(DsdMedia3Extractor(), AiffMedia3Extractor(), *base.createExtractors(uri, responseHeaders))
}
