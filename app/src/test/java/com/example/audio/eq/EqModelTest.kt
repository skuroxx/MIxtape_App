package com.example.audio.eq

import android.media.AudioDeviceInfo
import com.example.player.dsp.SoundEqTestFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain JVM tests (no Android runtime) of the profile model: shared fallback, device independence, and the
 * non-destructive "use shared settings" archive.
 */
class EqModelTest {
    private val rich get() = SoundEqTestFixtures.richConfiguredSettings()

    @Test
    fun editingTheSharedProfileNeverTouchesAnyDeviceProfile() {
        val s = rich
        val edited = s.withDefaultEqProfile(s.defaultEqProfile().copy(eqPreset = "Bass Boost", preampDb = -5f, autoEqStrength = 10))
        assertEquals(s.eqDeviceProfiles, edited.eqDeviceProfiles)          // the stored string is byte-identical
        assertEquals(s.deviceEqProfiles(), edited.deviceEqProfiles())
        assertEquals("Bass Boost", edited.defaultEqProfile().eqPreset)
    }

    @Test
    fun editingADeviceProfileNeverTouchesTheSharedOrOtherDeviceProfiles() {
        val s = rich
        val bt = s.eqProfileFor(OutputKind.BLUETOOTH)
        val edited = s.withEqProfile(OutputKind.BLUETOOTH, bt.copy(eqPreset = "Vocal Boost", autoEqStrength = 20))
        assertEquals(s.defaultEqProfile(), edited.defaultEqProfile())
        assertEquals(s.deviceEqProfiles()[OutputKind.USB], edited.deviceEqProfiles()[OutputKind.USB])
        assertEquals("Vocal Boost", edited.deviceEqProfiles()[OutputKind.BLUETOOTH]!!.eqPreset)
    }

    @Test
    fun anOutputWithoutItsOwnProfileFallsBackToTheSharedOneAndAnOutputWithOneUsesIt() {
        val s = rich
        val routing = s.eqRouting(null)
        assertEquals(routing.default, routing.resolve(OutputKind.WIRED))
        assertEquals(routing.default, routing.resolve(OutputKind.SPEAKER))
        assertEquals(routing.devices[OutputKind.BLUETOOTH], routing.resolve(OutputKind.BLUETOOTH))
        assertTrue(routing.devices.containsKey(OutputKind.USB))
        // manual selection: the pinned output's profile is used whatever Android reports
        val pinned = s.copy(eqAutoSwitch = false, eqManualOutput = "usb").eqRouting(null)
        assertEquals(pinned.devices[OutputKind.USB], pinned.resolve(OutputKind.SPEAKER))
        assertEquals(OutputKind.USB, pinned.activeKind(OutputKind.WIRED))
    }

    @Test
    fun aSongPresetStillOverridesTheProfilePreset() {
        val r = rich.eqRouting("Concert Hall").resolve(OutputKind.BLUETOOTH)
        assertEquals("Concert Hall", r.eqPreset)
        assertTrue(r.eqEnabled)
    }

    @Test
    fun useSharedSettingsArchivesTheProfileInsteadOfDeletingIt() {
        val s = rich
        val removed = s.withDeviceEqProfileArchived(OutputKind.BLUETOOTH)
        assertFalse(removed.deviceEqProfiles().containsKey(OutputKind.BLUETOOTH))
        assertEquals(s.deviceEqProfiles()[OutputKind.BLUETOOTH], removed.archivedDeviceEqProfiles()[OutputKind.BLUETOOTH])
        assertEquals(s.deviceEqProfiles()[OutputKind.USB], removed.deviceEqProfiles()[OutputKind.USB])   // other outputs untouched
        assertEquals(s.defaultEqProfile(), removed.defaultEqProfile())                                    // shared untouched
        // and the output now really follows the shared profile
        val routing = removed.eqRouting(null)
        assertEquals(routing.default, routing.resolve(OutputKind.BLUETOOTH))
    }

    @Test
    fun restoreIsAnExactUndo() {
        val s = rich
        val restored = s.withDeviceEqProfileArchived(OutputKind.BLUETOOTH).withDeviceEqProfileRestored(OutputKind.BLUETOOTH)
        assertEquals(s, restored)                                    // not one field differs, including the encoded strings
        assertTrue(restored.archivedDeviceEqProfiles().isEmpty())
    }

    @Test
    fun restoreNeverOverwritesANewerProfileAndRemovingNothingIsANoOp() {
        val s = rich
        val removed = s.withDeviceEqProfileArchived(OutputKind.BLUETOOTH)
        val recustomised = removed.withDeviceEqProfile(OutputKind.BLUETOOTH, removed.defaultEqProfile().copy(eqPreset = "Vocal Boost"))
        val after = recustomised.withDeviceEqProfileRestored(OutputKind.BLUETOOTH)
        assertEquals(recustomised, after)                            // the newer profile wins; the archive is kept
        assertTrue(after.archivedDeviceEqProfiles().containsKey(OutputKind.BLUETOOTH))
        assertEquals(s, s.withDeviceEqProfileArchived(OutputKind.WIRED))      // wired had no profile: nothing to archive
        assertEquals(s, s.withDeviceEqProfileRestored(OutputKind.WIRED))      // nothing archived: nothing to restore
        assertNull(s.archivedDeviceEqProfiles()[OutputKind.WIRED])
    }

    @Test
    fun profilesWithAwkwardTextSurviveTheStoredEncoding() {
        val awkward = EqProfile(
            eqEnabled = true, eqPreset = "Acoustic Neutral", autoEqEnabled = true,
            autoEqName = "Name = with \\ backslash\nand newline · ü", autoEqPath = "oratory1990/over-ear/AKG%20K701",
            autoEqProfile = "Preamp: -6.1 dB\r\nFilter 1: ON PK Fc 1000 Hz Gain 3 dB Q 1\r\n", autoEqStrength = 35,
            customEnabled = true, customEq = "Preamp: -1 dB\nFilter 1: ON LSC Fc 80 Hz Gain 2 dB Q 0.7\n"
        )
        val s = com.example.data.model.UserSettings().withDeviceEqProfile(OutputKind.WIRED, awkward)
        assertEquals(awkward, s.deviceEqProfiles()[OutputKind.WIRED])
        assertEquals(awkward, s.withDeviceEqProfileArchived(OutputKind.WIRED).archivedDeviceEqProfiles()[OutputKind.WIRED])
    }

    @Test
    fun javaRouteDecisionTypeNumbersMatchAndroidsRealConstants() {
        // RouteDecision is pure Java with literal numbers; these are the constants it must agree with.
        val usb = listOf(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_USB_HEADSET)
        val wired = listOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL, AudioDeviceInfo.TYPE_AUX_LINE)
        val bt = listOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_HEARING_AID,
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST)
        val speaker = listOf(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE)
        usb.forEach { assertEquals("type $it", RouteDecision.USB, RouteDecision.kindOf(it)) }
        wired.forEach { assertEquals("type $it", RouteDecision.WIRED, RouteDecision.kindOf(it)) }
        bt.forEach { assertEquals("type $it", RouteDecision.BLUETOOTH, RouteDecision.kindOf(it)) }
        speaker.forEach { assertEquals("type $it", RouteDecision.SPEAKER, RouteDecision.kindOf(it)) }
        listOf(AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_DOCK, AudioDeviceInfo.TYPE_REMOTE_SUBMIX)
            .forEach { assertNull("type $it", RouteDecision.kindOf(it)) }
        // every OutputKind key the Java side can return is a real OutputKind
        listOf(RouteDecision.USB, RouteDecision.WIRED, RouteDecision.BLUETOOTH, RouteDecision.SPEAKER)
            .forEach { assertEquals(it, OutputKind.fromKey(it).key) }
    }
}
