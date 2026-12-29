package com.example.audio.eq

import com.example.audio.autoeq.AutoEqFilter
import com.example.audio.autoeq.AutoEqFilter.Type

/**
 * "Bass & Punch": tone filters run after the EQ. A low shelf for weight, a bump around 100 Hz for the kick, a dip in
 * the low mids so the extra bass does not turn muddy, and a little presence so the drum attack stays sharp.
 * The headroom planner sees these like any other boost and lowers the gain stage to suit, so the limiter is not left
 * to crush them.
 */
enum class BassPunch(val label: String, val blurb: String, val filters: List<AutoEqFilter>) {
    OFF("Off", "No extra bass", emptyList()),
    /** Treble only, shaped to the measured gap to another player: about +2 dB at 4-8 kHz rising to +6 dB above 12 kHz. */
    CRISP(
        "Crisp", "Brighter, clearer top end. No added bass",
        listOf(AutoEqFilter(Type.HIGH_SHELF, 9000f, 6f, 0.7f))
    ),
    PUNCH(
        "Punch", "Tighter kick, fuller bass, open top end",
        listOf(
            AutoEqFilter(Type.LOW_SHELF, 65f, 3f, 0.7f),
            AutoEqFilter(Type.PEAKING, 100f, 1.5f, 1.2f),
            AutoEqFilter(Type.PEAKING, 3500f, 1.5f, 1f),
            AutoEqFilter(Type.HIGH_SHELF, 9000f, 2f, 0.7f)
        )
    ),
    HEAVY(
        "Heavy", "A lot more low end. Overall volume drops a little to make room",
        listOf(
            AutoEqFilter(Type.LOW_SHELF, 65f, 6f, 0.7f),
            AutoEqFilter(Type.PEAKING, 100f, 2.5f, 1.2f),
            AutoEqFilter(Type.PEAKING, 280f, -2f, 1f),
            AutoEqFilter(Type.PEAKING, 3500f, 1.5f, 1f),
            AutoEqFilter(Type.HIGH_SHELF, 9000f, 2f, 0.7f)
        )
    );

    companion object {
        fun from(name: String): BassPunch = entries.firstOrNull { it.name == name } ?: OFF
    }
}
