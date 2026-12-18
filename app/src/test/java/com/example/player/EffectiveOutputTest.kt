package com.example.player

import com.example.audio.eq.EqProfile
import com.example.audio.eq.OutputKind
import com.example.audio.eq.ResolvedEq
import com.example.audio.eq.EqRouting
import com.example.audio.eq.eqRouting
import com.example.audio.eq.withDefaultEqProfile
import com.example.audio.eq.withDeviceEqProfile
import com.example.data.model.UserSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class EffectiveOutputTest {
    private val shared = ResolvedEq(preampDb = 8f)
    private val routing = EqRouting(
        default = shared,
        devices = mapOf(OutputKind.BLUETOOTH to ResolvedEq(preampDb = -3f), OutputKind.WIRED to ResolvedEq(preampDb = 4f))
    )

    @Test fun deviceProfileWinsOverSharedPreamp() {
        assertEquals(-3f, EffectiveOutput.resolve(routing, shared, OutputKind.BLUETOOTH).preampDb, 0f)
        assertEquals(4f, EffectiveOutput.resolve(routing, shared, OutputKind.WIRED).preampDb, 0f)
        assertEquals("no override: shared applies", 8f, EffectiveOutput.resolve(routing, shared, OutputKind.SPEAKER).preampDb, 0f)
    }

    @Test fun switchingOutputAndBackRestoresThePreviousValue() {
        val seq = listOf(OutputKind.BLUETOOTH, OutputKind.WIRED, OutputKind.BLUETOOTH).map { EffectiveOutput.resolve(routing, shared, it).preampDb }
        assertEquals(listOf(-3f, 4f, -3f), seq)
    }

    @Test fun manualSelectionIgnoresDetectedRoute() {
        val r = routing.copy(autoSwitch = false, manual = OutputKind.WIRED)
        assertEquals(4f, EffectiveOutput.resolve(r, shared, OutputKind.SPEAKER).preampDb, 0f)
    }

    @Test fun noRoutingTableFallsBackToTheSharedMirror() {
        assertEquals(8f, EffectiveOutput.resolve(null, shared, OutputKind.BLUETOOTH).preampDb, 0f)
    }

    @Test fun nonFinitePreampBecomesZero() {
        assertEquals(0f, EffectiveOutput.resolve(null, ResolvedEq(preampDb = Float.NaN), OutputKind.SPEAKER).preampDb, 0f)
    }

    @Test fun changingTheSharedProfileNeverTouchesSavedDeviceProfilesAndSurvivesTheStoredText() {
        var s = UserSettings().withDeviceEqProfile(OutputKind.BLUETOOTH, EqProfile(preampDb = -3f))
            .withDeviceEqProfile(OutputKind.WIRED, EqProfile(preampDb = 4f))
        val before = s.eqDeviceProfiles
        s = s.withDefaultEqProfile(EqProfile(preampDb = 11f))
        assertEquals("device text unchanged", before, s.eqDeviceProfiles)
        // "restart": only the stored strings survive, rebuild the routing from a copy that carries just them
        val restarted = UserSettings().copy(
            soundPreampDb = s.soundPreampDb, eqDeviceProfiles = s.eqDeviceProfiles
        )
        val r = restarted.eqRouting(null)
        assertEquals(-3f, EffectiveOutput.resolve(r, r.default, OutputKind.BLUETOOTH).preampDb, 0f)
        assertEquals(4f, EffectiveOutput.resolve(r, r.default, OutputKind.WIRED).preampDb, 0f)
        assertEquals(11f, EffectiveOutput.resolve(r, r.default, OutputKind.SPEAKER).preampDb, 0f)
    }
}
