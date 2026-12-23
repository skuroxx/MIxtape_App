package com.example.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputSelectionTest {
    private val speaker = OutputCandidate(1, OutputSelection.keyOf(2, "", "Speaker"), 2, "Speaker")
    private val buds = OutputCandidate(2, OutputSelection.keyOf(8, "AA:BB", "Buds"), 8, "Buds")
    private val dac = OutputCandidate(3, OutputSelection.keyOf(11, "card=1", "DAC"), 11, "DAC")
    private val all = listOf(speaker, buds, dac)

    @Test fun theListenersChoiceWinsWhenItIsConnected() =
        assertEquals(buds, OutputSelection.pick(buds.key, preferUsb = true, devices = all))

    @Test fun aChoiceThatIsNotConnectedFallsBackToTheUsbDacRule() {
        assertEquals(dac, OutputSelection.pick("8|gone", preferUsb = true, devices = all))
        assertNull(OutputSelection.pick("8|gone", preferUsb = false, devices = all))
    }

    @Test fun withNoChoiceTheUsbRuleStillAppliesAndOtherwiseTheSystemDecides() {
        assertEquals(dac, OutputSelection.pick("", preferUsb = true, devices = all))
        assertNull(OutputSelection.pick("", preferUsb = false, devices = all))
        assertNull(OutputSelection.pick("", preferUsb = true, devices = listOf(speaker, buds)))
    }

    @Test fun aKeySurvivesReconnectingBecauseItUsesTheAddressNotTheId() {
        val before = OutputSelection.keyOf(8, "AA:BB", "Buds")
        val after = OutputSelection.keyOf(8, "AA:BB", "Buds")
        assertEquals(before, after)
        assertEquals("8|Buds", OutputSelection.keyOf(8, "", "Buds"))
    }

    @Test fun onlyMusicOutputsAreOffered() {
        assertTrue(OutputSelection.isSelectable(2))    // speaker
        assertTrue(OutputSelection.isSelectable(8))    // bluetooth a2dp
        assertTrue(OutputSelection.isSelectable(11))   // usb
        assertTrue(OutputSelection.isSelectable(4))    // wired headphones
        assertFalse(OutputSelection.isSelectable(1))   // earpiece
        assertFalse(OutputSelection.isSelectable(7))   // bluetooth call (SCO)
        assertFalse(OutputSelection.isSelectable(25))  // remote submix
    }

    @Test fun usbTypesAreRecognisedForBitPerfect() {
        assertTrue(OutputSelection.isUsb(11)); assertTrue(OutputSelection.isUsb(22)); assertFalse(OutputSelection.isUsb(8))
    }

    @Test fun labelsAreReadableNotJargon() {
        assertEquals("Phone speaker", OutputSelection.typeLabel(2))
        assertEquals("Bluetooth", OutputSelection.typeLabel(8))
        assertEquals("USB audio", OutputSelection.typeLabel(22))
    }
}
