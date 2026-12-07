package com.gamecaption.tv

import com.gamecaption.shared.PixelBounds
import com.gamecaption.shared.TvRegions
import com.gamecaption.shared.capturePixels
import kotlin.test.Test
import kotlin.test.assertEquals

class HdmiDiagnosticsTest {
    @Test
    fun fullScreenOverridesTheSubtitleCropWithoutChangingTheSavedSelection() {
        val saved = TvRegions.initial
        val full = checkNotNull(diagnosticRegion(true) { error("Full-screen mode should bypass region matching") })
        assertEquals(PixelBounds(0, 0, 960, 540), full.area.capturePixels(960, 540))
        val subtitle = checkNotNull(diagnosticRegion(false) { saved.current })
        assertEquals(PixelBounds(77, 383, 883, 508), subtitle.area.capturePixels(960, 540))
    }
}
