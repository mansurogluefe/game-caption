package com.gamecaption.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SubtitleFilterTest {
    @Test
    fun stabilizesDeduplicatesAndClearsSubtitles() {
        val filter = SubtitleFilter()
        assertNull(filter.accept("Where is the control room?"))
        assertEquals(SubtitleFilter.Event.Text("Where is the control room?"), filter.accept("Where is the control room?"))
        assertNull(filter.accept("Where is the contro1 room"))
        assertNull(filter.accept(" WHERE IS THE CONTROL ROOM. "))
        repeat(2) { assertNull(filter.accept("")) }
        assertEquals(SubtitleFilter.Event.Empty, filter.accept(""))
        assertNull(filter.accept(""))
        assertNull(filter.accept("Where is the control room?"))
        assertEquals(SubtitleFilter.Event.Text("Where is the control room?"), filter.accept("Where is the control room?"))
    }

    @Test
    fun transientFramesDoNotReplacePreviousCaption() {
        val filter = SubtitleFilter()
        assertNull(filter.accept("Go"))
        assertNull(filter.accept("No"))
        assertNull(filter.accept("Go"))
        assertEquals(SubtitleFilter.Event.Text("Go"), filter.accept("Go"))
    }
}
