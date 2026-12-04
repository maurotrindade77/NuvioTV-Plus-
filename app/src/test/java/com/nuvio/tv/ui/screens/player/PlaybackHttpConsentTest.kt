package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.network.MediaRedirectStop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackHttpConsentTest {
    @Test fun `only an HTTP block offers one permission that survives an internal rebuild`() {
        val state = PlaybackHttpConsent()
        val attempt = state.beginAttempt()
        for (reason in MediaRedirectStop.entries - setOf(MediaRedirectStop.DOWNGRADE, MediaRedirectStop.INSECURE_RESOURCE)) {
            assertNull(state.offer(attempt, reason))
        }
        assertEquals(attempt, state.offer(attempt, MediaRedirectStop.DOWNGRADE))
        assertTrue(state.confirm(attempt))
        assertFalse(state.confirm(attempt))
        val firstPermit = requireNotNull(state.permit)
        val rebuild = state.beginAttempt()
        assertFalse(firstPermit.active)
        assertTrue(requireNotNull(state.permit).active)
        assertNull(state.offer(rebuild, MediaRedirectStop.INSECURE_RESOURCE))
        state.endSource()
        assertNull(state.permit)
    }

    @Test fun `late failures and clicks cannot authorize a new episode or the same URL reselected`() {
        val state = PlaybackHttpConsent()
        val original = state.beginAttempt()
        assertEquals(original, state.offer(original, MediaRedirectStop.DOWNGRADE))
        state.endSource()
        val next = state.beginAttempt()
        assertNull(state.offer(original, MediaRedirectStop.DOWNGRADE))
        assertFalse(state.confirm(original))
        assertNull(state.permit)
        assertEquals(next, state.offer(next, MediaRedirectStop.INSECURE_RESOURCE))
        assertTrue(state.confirm(next))
    }
}
