package com.nuvio.tv.ui.screens.player

import org.junit.Assert.*
import org.junit.Test

class C46PlaybackTest {
    @Test fun exactPositionIsRequiredBeforeEitherRendererCanStart() {
        var allowed = 0
        for (verified in listOf(true, false)) for (actual in listOf(-1L, 999L, 1000L, 1001L))
            for (time in listOf(799L, 1599L, 1600L, 1900L)) for (current in listOf(true, false)) {
                val check = CheckedOpening(1600L, { time }) { current }
                val expected = verified && actual == 1000L && time < 1600L && current
                assertEquals(expected, check.confirm(verified, 1000L, actual))
                check.reject("LATE")
                assertFalse(check.pending())
                assertEquals(expected, check.decision == "OPEN")
                if (expected) allowed++
            }
        assertEquals(2, allowed)
    }

    @Test fun expiryOrWindowChangeWhileSeekingCannotReopenTheGate() {
        var current = true
        var now = 700L
        val expired = CheckedOpening(1600L, { now }) { current }
        assertTrue(expired.pending())
        now = 1600L
        assertFalse(expired.confirm(true, 142000L, 142000L))
        assertEquals("EXPIRED", expired.decision)
        now = 700L
        val moved = CheckedOpening(1600L, { now }) { current }
        current = false
        assertFalse(moved.pending())
        current = true
        assertFalse(moved.confirm(true, 0L, 0L))
        assertEquals("CHANGED", moved.decision)
    }

    @Test fun openingFailureCancellationAndUnmatchedPeriodAreTerminal() {
        for (reason in listOf("NO_PERIOD","PLAYER","INITIALIZATION","SEEK","UNPROVEN")) {
            val check = CheckedOpening(1600L, { 600L }) { true }
            check.reject(reason)
            assertFalse(check.confirm(true, 1L, 1L))
            assertEquals(reason, check.decision)
        }
    }

    @Test fun commitRequiresTheFullReserveButNeverExtendsValidity() {
        assertTrue(HlsSceneProbe.canCommit(1600, 800))
        assertFalse(HlsSceneProbe.canCommit(1600, 801))
        assertFalse(HlsSceneProbe.canCommit(1600, 1600))
    }
}
