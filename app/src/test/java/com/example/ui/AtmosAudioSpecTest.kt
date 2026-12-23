package com.example.ui

import com.example.ui.screens.formatPlayerAudioSpec
import org.junit.Assert.assertEquals
import org.junit.Test

class AtmosAudioSpecTest {
    @Test fun atmosBadgeKeepsTheAtmosNameAndRate() {
        assertEquals(
            "DOLBY ATMOS \u00B7 48 kHz",
            formatPlayerAudioSpec(0, 48000, "DOLBY ATMOS \u2022 E-AC-3 JOC \u2022 48 kHz")
        )
    }
}
