package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveWindowPlaybackRecoveryTest {
    @Test
    fun `a paused live player seeks and prepares in place and READY cancels the deadline`() = runTest {
        val fixture = Fixture(this)
        assertTrue(fixture.recover(resetError(), knownLive = true))
        assertTrue(fixture.recovery.isRecovering)
        verifyOrder { fixture.player.seekToDefaultPosition(); fixture.player.prepare() }
        fixture.ready()
        advanceTimeBy(LiveWindowPlaybackRecovery.WATCHDOG_MS + 1)
        assertFalse(fixture.recovery.isRecovering)
        assertFalse(fixture.player.playWhenReady)
        assertEquals(0, fixture.errors)
        verify(exactly = 0) {
            fixture.player.stop()
            fixture.player.play()
            fixture.player.playWhenReady = any()
            fixture.player.clearMediaItems()
        }
    }

    @Test
    fun `repeat failures exhaust the budget and late READY cannot restart the stopped player`() = runTest {
        val fixture = Fixture(this)
        repeat(2) {
            assertTrue(fixture.recover(behindWindow(), knownLive = false))
            fixture.ready()
        }
        assertTrue(fixture.recover(behindWindow(), knownLive = true))
        assertTrue(fixture.recovery.failed)
        assertFalse(fixture.recovery.onPlaybackStateChanged(Player.STATE_READY))
        assertTrue(fixture.recover(behindWindow(), knownLive = true))
        assertEquals(1, fixture.errors)
        verify(exactly = 2) { fixture.player.prepare() }
        verify(exactly = 1) { fixture.player.stop() }
        verify(exactly = 0) { fixture.player.play() }
    }

    @Test
    fun `a stuck prepare times out once while stale timers leave replacement untouched`() = runTest {
        val timedOut = Fixture(this)
        val replaced = Fixture(this)
        val revoked = Fixture(this)
        assertTrue(timedOut.recover(behindWindow(), knownLive = true))
        assertTrue(replaced.recover(behindWindow(), knownLive = true))
        assertTrue(revoked.recover(behindWindow(), knownLive = true))
        runCurrent()
        replaced.current = false
        revoked.policyCurrent = false
        advanceTimeBy(LiveWindowPlaybackRecovery.WATCHDOG_MS + 1)
        assertEquals(1, timedOut.errors)
        assertFalse(timedOut.recovery.onPlaybackStateChanged(Player.STATE_READY))
        for (fixture in listOf(replaced, revoked)) {
            assertEquals(0, fixture.errors)
            verify(exactly = 0) { fixture.player.stop() }
        }
        verify(exactly = 1) { timedOut.player.stop() }
    }

    @Test
    fun `only a typed reset on confirmed live media can start the live recovery`() = runTest {
        val fixture = Fixture(this)
        assertFalse(fixture.recover(resetError(), knownLive = false))
        assertFalse(fixture.recover(PlaybackException("fixture", IOException(), PlaybackException.ERROR_CODE_IO_UNSPECIFIED),
            knownLive = true))
        assertFalse(fixture.recover(PlaybackException("fixture", IOException(), PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS),
            knownLive = true))
        verify(exactly = 0) { fixture.player.prepare() }
        assertTrue(fixture.recover(resetError(), knownLive = true))
        // A second error while prepare is active terminates rather than starting a second prepare.
        assertTrue(fixture.recover(resetError(), knownLive = true))
        assertEquals(1, fixture.errors)
        verify(exactly = 1) { fixture.player.prepare() }
    }

    private class Fixture(scope: TestScope) {
        var current = true
        var policyCurrent = true
        var errors = 0
        private var state = Player.STATE_IDLE
        val player = mockk<Player>(relaxed = true) {
            every { playbackState } answers { state }
            every { playWhenReady } returns false
            every { prepare() } answers { state = Player.STATE_BUFFERING }
        }
        val recovery = LiveWindowPlaybackRecovery(scope, player, isCurrent = { current }, clockMs = { scope.testScheduler.currentTime })

        fun recover(error: PlaybackException, knownLive: Boolean) = recovery.handle(error, knownLive,
            isPolicyCurrent = { policyCurrent }, onStart = {}, onFailure = { errors++ })

        fun ready() {
            state = Player.STATE_READY
            assertTrue(recovery.onPlaybackStateChanged(state))
        }
    }

    private fun resetError() = PlaybackException("fixture", HlsPlaylistTracker.PlaylistResetException(mockk<Uri>(relaxed = true)),
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED)

    private fun behindWindow() = PlaybackException("fixture", null, PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW)
}
