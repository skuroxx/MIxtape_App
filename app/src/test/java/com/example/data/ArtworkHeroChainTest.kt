package com.example.data

import com.example.data.model.ArtworkRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkHeroChainTest {
    @Test fun lowResYouTubeFrameIsRaisedToMaxResFirst() {
        val chain = ArtworkRegistry.heroChain("https://i.ytimg.com/vi/abcdefghijk/default.jpg", "", 2048)
        assertEquals("https://i.ytimg.com/vi/abcdefghijk/maxresdefault.jpg", chain.first())
        assertTrue(chain.contains("https://i.ytimg.com/vi/abcdefghijk/hqdefault.jpg"))
    }

    @Test fun googleCoverRequestsFullSizeFirstAndKeepsOriginalAsLastResort() {
        val url = "https://lh3.googleusercontent.com/abc=w226-h226-l90-rj"
        val chain = ArtworkRegistry.heroChain(url, "", 2048)
        assertTrue(chain.first().contains("w2048-h2048"))
        assertEquals(url, chain.last())
    }

    @Test fun catalogueMasterIsUsedAsGiven_andBlankNeverEmptiesTheChain() {
        val apple = "https://is1-ssl.mzstatic.com/image/thumb/x/2000x2000bb.jpg"
        assertEquals(apple, ArtworkRegistry.heroChain(apple, "", 2048).first())
        assertEquals(listOf(""), ArtworkRegistry.heroChain("", "", 2048))
    }
}
