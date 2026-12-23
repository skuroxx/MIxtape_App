package com.example.player.atmos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AtmosCompatibilityTest {
    @Test fun nothingMeansUnsupported() {
        val c = decideAtmosRoute(AtmosDeviceFacts())
        assertEquals(AtmosRoute.UNSUPPORTED, c.route)
        assertFalse(c.canPlay)
    }

    @Test fun passthroughBeatsDecoders() {
        val f = AtmosDeviceFacts(jocDecoder = true, eac3Decoder = true, passthroughJoc = true)
        assertEquals(AtmosRoute.PASSTHROUGH, decideAtmosRoute(f).route)
        assertEquals(AtmosRoute.PASSTHROUGH, decideAtmosRoute(AtmosDeviceFacts(passthroughEac3 = true)).route)
    }

    @Test fun jocDecoderIsFullAtmos() {
        assertEquals(AtmosRoute.DECODED_ATMOS, decideAtmosRoute(AtmosDeviceFacts(jocDecoder = true)).route)
        assertEquals("Decoded and spatialised", decideAtmosRoute(AtmosDeviceFacts(jocDecoder = true, spatializerActive = true)).headline)
    }

    @Test fun plainEac3DecoderOnlyPlaysTheCore() {
        val c = decideAtmosRoute(AtmosDeviceFacts(eac3Decoder = true))
        assertEquals(AtmosRoute.DECODED_CORE, c.route)
        assertTrue(c.canPlay)
    }

    @Test fun deliveryFollowsTheAudioTrackEncoding() {
        // 6 = ENCODING_E_AC3, 18 = ENCODING_E_AC3_JOC, 2 = PCM16
        assertEquals(AtmosPlaybackEngine.Delivery.PASSTHROUGH, AtmosPlaybackEngine.deliveryFor(18, 6))
        assertEquals(AtmosPlaybackEngine.Delivery.PASSTHROUGH, AtmosPlaybackEngine.deliveryFor(6, 6))
        assertEquals(AtmosPlaybackEngine.Delivery.DECODED, AtmosPlaybackEngine.deliveryFor(2, 6))
        assertEquals(AtmosPlaybackEngine.Delivery.UNKNOWN, AtmosPlaybackEngine.deliveryFor(0, 0))
    }
}
