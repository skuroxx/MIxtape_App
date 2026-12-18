package com.example.player

import org.junit.Assert.assertEquals
import org.junit.Test

class BitrateLabelTest {
    @Test fun streamKeepsResolverValueWhenPlayerReportsAnother() = assertEquals(141, chooseBitrateKbps(false, 141, 160))
    @Test fun streamTakesPlayerValueOnlyWhenNoneYet() = assertEquals(160, chooseBitrateKbps(false, 0, 160))
    @Test fun fileUsesPlayerReading() = assertEquals(900, chooseBitrateKbps(true, 320, 900))
    @Test fun fileKeepsCurrentWhenPlayerReportsNothing() = assertEquals(320, chooseBitrateKbps(true, 320, 0))
}
