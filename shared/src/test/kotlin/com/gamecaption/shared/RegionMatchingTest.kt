package com.gamecaption.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RegionMatchingTest {
    @Test
    fun projectsCaptureCoordinatesIntoAnInsetOverlayWindow() {
        val area = RegionBounds(.55f, .45f, .85f, .55f)
        assertEquals(PixelBounds(594, 1053, 918, 1287), area.capturePixels(1080, 2340))
        assertEquals(PixelBounds(570, 917, 894, 1151), area.capturePixels(1080, 2340, 24, 136))
    }

    @Test
    fun matchesSimilarStructureButRejectsDifferentLayout() {
        val reference = List(SIGNATURE_COLUMNS * SIGNATURE_ROWS) { if (it % SIGNATURE_COLUMNS < 6) 220 else 20 }
        assertEquals(1f, regionSimilarity(reference, reference))
        assertTrue(regionSimilarity(reference, reference.map { it + 12 }) > .90f)
        assertTrue(regionSimilarity(reference, reference.reversed()) < .80f)
        assertEquals(0f, regionSimilarity(reference, emptyList()))
    }

    @Test
    fun waitsForRepeatedMatchesAndUsesLowerReleaseThreshold() {
        val matcher = RegionMatcher()
        fun sample(score: Float) = matcher.update(listOf(RegionScore("phone", score, .9f)))
        assertNull(sample(.97f))
        assertEquals("phone", sample(.98f))
        assertEquals("phone", sample(.86f))
        assertEquals("phone", sample(.3f))
        assertEquals("phone", sample(.35f))
        assertNull(sample(.2f))
    }

    @Test
    fun choosesLargestFittingFontAndKeepsMinimumForEllipsis() {
        assertEquals(24, fitFontSize(8, 52) { it <= 24 })
        assertEquals(52, fitFontSize(8, 52) { true })
        assertEquals(8, fitFontSize(8, 52) { false })
    }
}
