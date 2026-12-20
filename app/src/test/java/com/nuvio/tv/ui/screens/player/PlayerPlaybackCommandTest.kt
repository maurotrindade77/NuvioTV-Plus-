package com.nuvio.tv.ui.screens.player

import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.core.party.PartyRepository
import com.nuvio.tv.core.party.PartyUiState
import com.nuvio.tv.data.local.InternalPlayerEngine
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpModeState
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPlaybackCommandTest {
    @Test
    fun bufferingTogglePausesAndExplicitCommandsAreIdempotent() = runTest {
        val controller = mockk<PlayerRuntimeController>(relaxed = true)
        val player = mockk<ExoPlayer>(relaxed = true)
        val party = mockk<PartyRepository>()
        var playIntent = true
        var userPaused = false
        every { player.playWhenReady } answers { playIntent }
        every { player.playbackState } returns Player.STATE_BUFFERING
        every { player.isPlaying } returns false
        every { player.playerError } returns null
        every { player.pause() } answers { playIntent = false }
        every { player.play() } answers { playIntent = true }
        every { controller._exoPlayer } returns player
        every { controller.playbackRecovery } returns null
        every { controller.scope } returns backgroundScope
        // Playing again arms the stall watch. Supply the typed flow used to snapshot consent.
        every { controller.deviceLocalPlayerPreferences.playbackHttpMode.state } returns MutableStateFlow(
            PlaybackHttpModeState(policy = PlaybackHttpPolicy(PlaybackHttpMode.BLOCK), reading = false)
        )
        every { controller.hasRenderedFirstFrame } returns true
        every { controller.currentInternalPlayerEngine } returns InternalPlayerEngine.EXOPLAYER
        every { controller._uiState } returns MutableStateFlow(PlayerUiState())
        every { controller._playbackTimeline } returns MutableStateFlow(PlaybackTimelineState(isLive = true))
        every { controller.userPausedManually } answers { userPaused }
        every { controller.userPausedManually = any() } answers { userPaused = firstArg() }
        every { controller.party } returns party
        every { party.state } returns MutableStateFlow(PartyUiState())
        every { party.playback } returns MutableStateFlow(null)

        controller.onEvent(PlayerEvent.OnPlayPause, showPlaybackControls = false)
        assertTrue(userPaused)
        assertFalse(playIntent)
        controller.onEvent(PlayerEvent.OnSetPaused(true), showPlaybackControls = false)
        verify(exactly = 1) { player.pause() }
        verify(exactly = 0) { player.play() }

        controller.onEvent(PlayerEvent.OnSetPaused(false), showPlaybackControls = false)
        controller.onEvent(PlayerEvent.OnSetPaused(false), showPlaybackControls = false)
        assertFalse(userPaused)
        assertTrue(playIntent)
        verify(exactly = 1) { player.play() }
    }
}
