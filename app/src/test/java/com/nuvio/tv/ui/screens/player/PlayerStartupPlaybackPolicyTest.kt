package com.nuvio.tv.ui.screens.player

import androidx.media3.common.Player
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerStartupPlaybackPolicyTest {

    private fun baseState(
        shouldEnforceAutoplayOnFirstReady: Boolean = true,
        hasRenderedFirstFrame: Boolean = false,
        userPausedManually: Boolean = false,
        startPaused: Boolean = false,
        isTunneledPlayback: Boolean = false,
    ) = PlayerStartupPlaybackPolicy.ReadyState(
        shouldEnforceAutoplayOnFirstReady = shouldEnforceAutoplayOnFirstReady,
        hasRenderedFirstFrame = hasRenderedFirstFrame,
        userPausedManually = userPausedManually,
        startPaused = startPaused,
        isTunneledPlayback = isTunneledPlayback,
    )

    @Test
    fun firstReadyColdStartPrimesDecoderWithoutPlay() {
        val transition = PlayerStartupPlaybackPolicy.onStateReady(baseState())

        assertFalse(transition.nextState.shouldEnforceAutoplayOnFirstReady)
        val action = transition.action as PlayerStartupPlaybackPolicy.ReadyAction.ColdStartPrime
        assertTrue(action.setPlayWhenReady)
        assertFalse(action.callPlay)
    }

    @Test
    fun firstReadyTunneledStartsPlaybackImmediately() {
        val transition = PlayerStartupPlaybackPolicy.onStateReady(
            baseState(isTunneledPlayback = true)
        )

        assertTrue(transition.nextState.hasRenderedFirstFrame)
        val action = transition.action as PlayerStartupPlaybackPolicy.ReadyAction.TunneledFirstReady
        assertTrue(action.setPlayWhenReady)
        assertTrue(action.callPlay)
    }

    @Test
    fun tunneledReadyAndRenderedFrameUseTheSameRecoveryConfirmation() {
        mockkStatic("com.nuvio.tv.ui.screens.player.PlayerLoadingDiagnosticsKt")
        try {
            val controller = mockk<PlayerRuntimeController>(relaxed = true)
            val player = mockk<Player>()
            val session = PlaybackRecoverySession()
            val recovery = mockk<PlaybackRecoveryIncident>()
            var incident: PlaybackRecoveryIncident? = null
            var live = false
            val initial = PlayerUiState(showLoadingOverlay = true, loadingMessage = "Renewing", loadingProgress = .5f)
            val state = MutableStateFlow(initial)
            every { controller._uiState } returns state
            every { controller.playbackRecovery } answers { incident }
            every { controller.playbackRecoverySession } returns session
            every { controller.startupLoadingReportJob } returns null
            every { controller.recordLoadingDiagnosticEvent(any(), null, 1f, null) } returns Unit
            every { player.isCurrentMediaItemLive } answers { live }
            every { player.isCurrentMediaItemDynamic } answers { live }
            every { player.duration } answers { if (live) 40_000L else 8_000L }

            controller.finishExoFirstFrameLoading(player, "first_frame_ready")
            assertFalse("Normal startup must clear loading", state.value.showLoadingOverlay)

            incident = recovery
            state.value = initial
            session.continuity.observeWindow(1L, channel = true, live = true, dynamic = true, durationMs = 40_000L)
            controller.finishExoFirstFrameLoading(player, "first_frame_ready")
            controller.finishExoFirstFrameLoading(player, "first_frame_rendered")
            assertEquals(initial, state.value)
            verify(exactly = 1) { controller.recordLoadingDiagnosticEvent(any(), null, 1f, null) }

            live = true
            controller.finishExoFirstFrameLoading(player, "first_frame_ready")
            assertFalse(state.value.showLoadingOverlay)
            assertEquals(1f, state.value.loadingProgress)
            verify(exactly = 2) { controller.recordLoadingDiagnosticEvent(any(), null, 1f, null) }
        } finally {
            unmockkStatic("com.nuvio.tv.ui.screens.player.PlayerLoadingDiagnosticsKt")
        }
    }

    @Test
    fun firstReadyStartPausedDoesNothing() {
        val transition = PlayerStartupPlaybackPolicy.onStateReady(
            baseState(startPaused = true)
        )

        assertEquals(PlayerStartupPlaybackPolicy.ReadyAction.None, transition.action)
    }

    @Test
    fun secondReadyBeforeFirstFrameResumesPlayback() {
        val transition = PlayerStartupPlaybackPolicy.onStateReady(
            baseState(
                shouldEnforceAutoplayOnFirstReady = false,
                hasRenderedFirstFrame = false,
            )
        )

        val action = transition.action as PlayerStartupPlaybackPolicy.ReadyAction.PreFirstFrameResume
        assertTrue(action.setPlayWhenReady)
        assertTrue(action.callPlay)
    }

    @Test
    fun secondReadyAfterFirstFrameCallsPlayOnly() {
        val transition = PlayerStartupPlaybackPolicy.onStateReady(
            baseState(
                shouldEnforceAutoplayOnFirstReady = false,
                hasRenderedFirstFrame = true,
            )
        )

        val action = transition.action as PlayerStartupPlaybackPolicy.ReadyAction.PostFirstFrameResume
        assertTrue(action.callPlay)
    }

    @Test
    fun userPausedAfterFirstReadyGateDoesNothing() {
        val transition = PlayerStartupPlaybackPolicy.onStateReady(
            baseState(
                shouldEnforceAutoplayOnFirstReady = false,
                hasRenderedFirstFrame = true,
                userPausedManually = true,
            )
        )

        assertEquals(PlayerStartupPlaybackPolicy.ReadyAction.None, transition.action)
    }
}
