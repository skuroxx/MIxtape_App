package com.zionhuang.innertube.models.response

import kotlinx.serialization.Serializable

@Serializable
data class PipedResponse(
    val audioStreams: List<AudioStream> = emptyList(),
) {
    @Serializable
    data class AudioStream(
        val itag: Int = 0,
        val url: String = "",
        val bitrate: Int = 0,
        val mimeType: String = "",
    )
}
