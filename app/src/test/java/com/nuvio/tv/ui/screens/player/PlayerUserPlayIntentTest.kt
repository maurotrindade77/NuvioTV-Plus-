package com.nuvio.tv.ui.screens.player

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerUserPlayIntentTest {
    @Test
    fun bufferingAndReadyBothRespectPlayWhenReady() {
        for (state in listOf(Player.STATE_BUFFERING, Player.STATE_READY)) {
            assertTrue(hasExoUserPlayIntent(true, state, failed = false, awaitingAutoplay = false))
            assertFalse(hasExoUserPlayIntent(false, state, failed = false, awaitingAutoplay = false))
        }
    }

    @Test
    fun pendingColdStartCanBePausedBeforeThePlayerExists() {
        assertTrue(hasExoUserPlayIntent(false, null, failed = false, awaitingAutoplay = true))
        assertFalse(hasExoUserPlayIntent(false, null, failed = false, awaitingAutoplay = false))
    }

    @Test
    fun endedAndFailedKeepTheToggleOnTheResumePath() {
        assertFalse(hasExoUserPlayIntent(true, Player.STATE_ENDED, failed = false, awaitingAutoplay = false))
        assertFalse(hasExoUserPlayIntent(true, Player.STATE_IDLE, failed = true, awaitingAutoplay = true))
    }
}
