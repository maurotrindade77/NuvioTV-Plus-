package com.nuvio.tv.ui.screens.player

import org.junit.Assert.*
import org.junit.Test

class PlaybackSourceContinuityTest {
    @Test fun onlyAnEstablishedChannelRenewsAStaticSubstitute() {
        val continuity = PlaybackSourceContinuity()
        continuity.observeWindow(1, true, true, true, 90_000)
        assertNull(continuity.unexpectedEnd(true, true, false, 90_000))
        assertNull(continuity.unexpectedEnd(true, false, false, 90_000))
        assertEquals(PlaybackSourceContinuity.UnexpectedEnd.LIVE,
            continuity.unexpectedEnd(true, false, false, 8_000))
        continuity.observeWindow(2, true, false, false, 10_000)
        assertEquals(PlaybackSourceContinuity.UnexpectedEnd.LIVE,
            continuity.unexpectedEnd(true, false, false, 10_000))
        assertFalse(continuity.confirmsPlayback(false, false, 10_000))
        assertTrue(continuity.confirmsPlayback(true, true, 90_000))
        assertNull(PlaybackSourceContinuity().unexpectedEnd(true, false, false, 8_000))
        assertNull(continuity.unexpectedEnd(false, false, false, 8_000))
    }

    @Test fun vodReplacementRequiresInconsistencyAndKeepsTheMostRecentSeek() {
        val continuity = PlaybackSourceContinuity()
        assertNull(continuity.unexpectedEnd(false, false, false, 8_000))
        continuity.observeVod(900_000, 170_000)
        continuity.observeVod(900_000, 65_000)
        continuity.observeVod(8_000, 4_000)
        assertEquals(PlaybackSourceContinuity.UnexpectedEnd.VOD_REPLACEMENT,
            continuity.unexpectedEnd(false, false, false, 8_000))
        assertEquals(65_000L, continuity.vodPositionMs)
        assertNull(continuity.unexpectedEnd(false, false, false, 900_000))
    }

    @Test fun stableRecoveryDoesNotResetSessionLookupsOrRejectedLinks() {
        val session = PlaybackRecoverySession()
        assertTrue(session.useUrl("https://fixture.invalid/a"))
        assertTrue(session.reserveLookup(100L))
        assertTrue(session.useUrl("https://fixture.invalid/b"))
        assertFalse(session.reserveLookup(5_100L))
        session.deferForServer(55_000L, 15_000L)
        assertFalse(session.reserveLookup(69_999L))
        assertTrue(session.reserveLookup(70_000L))
        assertFalse(session.useUrl("https://fixture.invalid/a"))
        assertTrue(session.useUrl("https://fixture.invalid/c"))
        session.reset()
        assertTrue(session.reserveLookup(70_001L))
        assertTrue(session.useUrl("https://fixture.invalid/a"))
    }
}
