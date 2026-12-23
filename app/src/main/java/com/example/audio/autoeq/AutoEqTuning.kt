package com.example.audio.autoeq

/** Bass and tilt on top of a headphone profile, stored as one "# mx" comment line in the profile text. */
data class AutoEqTuning(val bassDb: Float = 0f, val tilt: Float = 0f) {
    /** Tilt (dB per octave, pivot near 1 kHz) is approximated with two wide shelves. */
    fun filters(): List<AutoEqFilter> = buildList {
        if (bassDb != 0f) add(AutoEqFilter(AutoEqFilter.Type.LOW_SHELF, 105f, bassDb, 0.7f))
        if (tilt != 0f) {
            add(AutoEqFilter(AutoEqFilter.Type.LOW_SHELF, 200f, -tilt * 4f, 0.5f))
            add(AutoEqFilter(AutoEqFilter.Type.HIGH_SHELF, 5000f, tilt * 4f, 0.5f))
        }
    }

    /** Adds the shelves and lowers the preamp by any extra peak, so nothing clips. */
    fun applyTo(p: AutoEqProfile): AutoEqProfile {
        if (filters().isEmpty()) return p
        val all = p.filters() + filters()
        val extra = AutoEqProfile.peakGainDb(all, 48000) - AutoEqProfile.peakGainDb(p.filters(), 48000)
        return AutoEqProfile(p.name, p.preampDb - extra.coerceAtLeast(0f), p.preampAuto, all)
    }

    fun responseDb(hz: Double): Double = AutoEqProfile.cascadeGainDb(filters(), hz, 48000)

    fun writeInto(text: String): String = strip(text).trimEnd() + "\n# mx $bassDb $tilt\n"

    companion object {
        fun read(text: String): AutoEqTuning {
            val v = text.lineSequence().firstOrNull { it.startsWith("# mx ") }?.split(' ') ?: return AutoEqTuning()
            return AutoEqTuning(v.getOrNull(2)?.toFloatOrNull() ?: 0f, v.getOrNull(3)?.toFloatOrNull() ?: 0f)
        }

        fun strip(text: String): String = text.lineSequence().filterNot { it.startsWith("# mx ") }.joinToString("\n")
    }
}
