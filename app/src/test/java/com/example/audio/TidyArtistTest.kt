package com.example.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class TidyArtistTest {
    @Test
    fun channelStyleNamesBecomeTheArtist() {
        assertEquals("The Weeknd", TrackMetadataFormatter.tidyArtist("The Weeknd - Topic"))
        assertEquals("Adele", TrackMetadataFormatter.tidyArtist("AdeleVEVO"))
        assertEquals("Adele", TrackMetadataFormatter.tidyArtist("Adele Official"))
        assertEquals("Daft Punk, Pharrell Williams", TrackMetadataFormatter.tidyArtist("Daft Punk, Pharrell Williams"))
        assertEquals("Unknown Artist", TrackMetadataFormatter.joinArtists("", null))
    }
}
