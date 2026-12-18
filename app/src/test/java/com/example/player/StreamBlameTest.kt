package com.example.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamBlameTest {
    @Test fun ourNetworkCacheDecoderAndOutputAreNotTheExtractorsFault() {
        listOf(
            StreamFailureCategory.NETWORK_INTERRUPTION,
            StreamFailureCategory.CORRUPT_CACHED_DATA,
            StreamFailureCategory.DECODER_FAILURE,
            StreamFailureCategory.AUDIO_RENDERER_FAILURE
        ).forEach { assertFalse("$it", StreamFailureClassifier.blamesStream(it)) }
    }

    @Test fun refusedGoneThrottledAndMalformedStreamsAreBlamed() {
        listOf(
            StreamFailureCategory.HTTP_AUTH_OR_EXPIRED_URL,
            StreamFailureCategory.INVALID_OR_GONE_URL,
            StreamFailureCategory.SERVER_THROTTLING,
            StreamFailureCategory.MALFORMED_MEDIA,
            StreamFailureCategory.UNSUPPORTED_MEDIA_FORMAT
        ).forEach { assertTrue("$it", StreamFailureClassifier.blamesStream(it)) }
    }
}
