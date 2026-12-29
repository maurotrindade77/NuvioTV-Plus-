package com.nuvio.tv.ui.screens.player

import org.junit.Assert.*
import org.junit.Test

class C48PlaybackTest {
    @Test fun cooldownIsRemovedOnlyFromFirstEmptyBuild() {
        for (attempt in 0L..3L) for (old in listOf(true,false)) for (transfer in listOf(true,false))
            assertEquals(attempt == 1L && !old && !transfer, !needsDecoderSettle(attempt,old,transfer))
    }
    @Test fun openingSamplesNeverBackfillOrContinuePastWindow() {
        val samples = OpeningSamples(100)
        assertEquals(listOf(1100L,2100L,4100L,8100L,16100L), (0L..60000L).filter(samples::due))
        val late = OpeningSamples(0)
        assertTrue(late.due(12000))
        assertFalse(late.due(12001))
        assertFalse(late.due(31000))
    }
    @Test fun latestPublishedReferenceDoesNotExpandProbeBudget() {
        assertEquals(19,HlsSceneProbe.clockAnchor(20))
        assertEquals(-1,HlsSceneProbe.clockAnchor(2))
        assertEquals(12,HlsSceneProbe.MAX_CALLS)
        assertEquals(2097152,HlsSceneProbe.MAX_BYTES)
        assertTrue(HlsSceneProbe.canCommit(1600,800))
        assertFalse(HlsSceneProbe.canCommit(1600,801))
    }
}
