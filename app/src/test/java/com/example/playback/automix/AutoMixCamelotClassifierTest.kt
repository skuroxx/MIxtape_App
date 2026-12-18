package com.example.playback.automix

import com.example.playback.automix.analysis.AutoMixCamelotClassifier
import com.example.playback.automix.analysis.HarmonicCompatibilityTier
import com.example.playback.automix.api.CamelotKey
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoMixCamelotClassifierTest {
    @Test
    fun parsesNotesToCamelot() {
        assertEquals(CamelotKey("8A"), AutoMixCamelotClassifier.parseToCamelotKey("A minor"))
        assertEquals(CamelotKey("6B"), AutoMixCamelotClassifier.parseToCamelotKey("A#"))
        assertEquals(CamelotKey.UNKNOWN, AutoMixCamelotClassifier.parseToCamelotKey("nope"))
    }

    @Test
    fun scoresWheelDistance() {
        val a8 = CamelotKey("8A")
        assertEquals(HarmonicCompatibilityTier.PERFECT_LOCK, AutoMixCamelotClassifier.evaluateCompatibility(a8, CamelotKey("9A")).tier)
        assertEquals(HarmonicCompatibilityTier.PERFECT_LOCK, AutoMixCamelotClassifier.evaluateCompatibility(a8, CamelotKey("8B")).tier)
        assertEquals(HarmonicCompatibilityTier.DISSONANT, AutoMixCamelotClassifier.evaluateCompatibility(a8, CamelotKey("1A")).tier)
    }
}
