package com.nuvio.tv.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Test

class RelativeSeekTargetTest {
    @Test fun `discrete commands accumulate their targets with direction changes and at the ends`() {
        val length = 160_000L
        val forward = List(5) { PlayerScrubRates.deltaMsForKeyRepeat(0, true) }
        val back = List(5) { PlayerScrubRates.deltaMsForKeyRepeat(0, false) }
        assertEquals(70_000L, forward.fold(20_000L) { pos, d -> relativeSeekTarget(pos, d, length) })
        assertEquals(20_000L, (forward + back).fold(20_000L) { pos, d -> relativeSeekTarget(pos, d, length) })
        assertEquals(160_000L, relativeSeekTarget(156_000L, forward.first(), length))
        assertEquals(0L, relativeSeekTarget(4_000L, back.first(), length))
    }

    @Test fun `holding the key accumulates the existing accelerated preview steps`() {
        val deltas = (0..4).map { PlayerScrubRates.deltaMsForKeyRepeat(it, true) }
        assertEquals(70_000L, deltas.fold(0L) { pos, d -> relativeSeekTarget(pos, d, 100_000L) })
        assertEquals(10_000L, relativeSeekTarget(0L, deltas.first(), -1L))
    }
}
