package com.nuvio.tv.ui.screens.player

import android.content.Context
import android.net.ConnectivityManager
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.ExoPlayer
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackSourceStableProgressTest {
    @Test fun advancingHlsWindowConfirmsRecoveryEvenAtAFixedPositionInsideTheWindow() = runTest {
        mockkStatic("com.nuvio.tv.ui.screens.player.PlayerLoadingDiagnosticsKt")
        try {
            val controller = mockk<PlayerRuntimeController>(relaxed = true)
            val exo = mockk<ExoPlayer>()
            val timeline = mockk<Timeline>()
            val context = mockk<Context>()
            val state = MutableStateFlow(PlayerUiState(showLoadingOverlay = true, isRenewingPlaybackSource = true))
            val session = PlaybackRecoverySession().apply {
                continuity.observeWindow(1L, channel = true, live = true, dynamic = true, durationMs = 8_000L)
                reserveLookup(0L)
            }
            var incident: PlaybackRecoveryIncident? = mockk()
            var windowOffsetUs = 0L
            every { controller.context } returns context
            every { context.getSystemService(ConnectivityManager::class.java) } returns null
            every { controller.scope } returns this
            every { controller._uiState } returns state
            every { controller._exoPlayer } returns exo
            every { controller.playbackRecoverySession } returns session
            every { controller.sourceRenewalBudget } returns SourceRenewalBudget()
            every { controller.playbackHttpConsent } returns PlaybackHttpConsent()
            every { controller.playbackRecovery } answers { incident }
            every { controller.playbackRecovery = any() } answers { incident = firstArg() }
            every { controller.recordLoadingDiagnosticEvent(any(), any(), any(), any()) } returns Unit
            every { exo.currentPosition } returns 1_000L
            every { exo.duration } returns 8_000L
            every { exo.playbackState } returns Player.STATE_READY
            every { exo.isPlaying } returns true
            every { exo.isCurrentMediaItemLive } returns true
            every { exo.isCurrentMediaItemDynamic } returns true
            every { exo.currentTimeline } returns timeline
            every { exo.currentMediaItemIndex } returns 0
            every { timeline.windowCount } returns 1
            every { timeline.getWindow(0, any<Timeline.Window>()) } answers {
                secondArg<Timeline.Window>().apply {
                    windowStartTimeMs = C.TIME_UNSET
                    positionInFirstPeriodUs = windowOffsetUs
                }
            }

            controller.scheduleStableProgressReset()
            runCurrent()
            windowOffsetUs += 12_000_000L
            advanceTimeBy(12_000L)
            runCurrent()
            assertNull(incident)
            assertFalse(state.value.isRenewingPlaybackSource)
            assertFalse(state.value.showLoadingOverlay)
            assertTrue(session.lookupWaitMs(12_000L) > 0L)
        } finally {
            unmockkStatic("com.nuvio.tv.ui.screens.player.PlayerLoadingDiagnosticsKt")
        }
    }
}
