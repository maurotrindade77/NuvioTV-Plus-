package com.nuvio.tv.ui.screens.player

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.ui.screens.player.PlaybackSourceRenewalControllerTest.Harness
import io.mockk.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

/** Exercise the actual controller extension, including hand-off, with a virtual monotonic clock. */
@OptIn(ExperimentalCoroutinesApi::class)
class C24RecoveryTest {
    private class Run(val h: Harness) {
        val c = h.controller
        val player = mockk<ExoPlayer>(relaxed = true)
        var watchdog: Job? = null
        var position = 863_208L
        var reserve = 120L
        var total = 166L
        var duration = 2_400_000L
        var state = Player.STATE_BUFFERING
        var preparing = 0
        var controls = 0
        init {
            every { c._exoPlayer } returns player
            var choice: RecoveryIntent? = null
            every { c.vodChoiceIntent } answers { choice }
            every { c.vodChoiceIntent = any() } answers { choice = firstArg() }
            every { c.stallWatchdogJob } answers { watchdog }
            every { c.stallWatchdogJob = any() } answers { watchdog = firstArg() }
            every { c.hasRenderedFirstFrame } returns true
            every { c.lastExoSeekAtMs } returns null
            every { c.pendingPreviewSeekPosition } returns null
            every { c.showControlsTemporarily() } answers { controls++ ; Unit }
            every { player.playbackState } answers { state }
            every { player.currentPosition } answers { position }
            every { player.bufferedPosition } answers { position + reserve }
            every { player.totalBufferedDuration } answers { total }
            every { player.duration } answers { duration }
            every { player.playWhenReady } returns true
            every { player.playerError } returns null
            every { player.isPlaying } answers { state == Player.STATE_READY }
            every { player.prepare() } answers { preparing++; c.onPlaybackRecoveryReady() }
        }
        fun close() {
            c.cancelPlaybackSourceRenewal()
            c.cancelStallWatchdog()
            assertNull(c.sourceRenewalJob)
            assertNull(c.stallWatchdogJob)
            verify(exactly = 0) { player.seekTo(any<Long>()) }
        }
    }

    private fun exercise(block: TestScope.(Run) -> Unit) = runTest {
        mockkStatic(SystemClock::class)
        val track = "com.nuvio.tv.ui.screens.player.PlayerRuntimeControllerTrackSelectionKt"
        mockkStatic(track)
        try {
            every { SystemClock.elapsedRealtime() } answers { testScheduler.currentTime }
            PlaybackSourceRenewalControllerTest().withMocks {
                val r = Run(Harness(this))
                try { block(r) } finally { r.close() }
            }
        } finally {
            unmockkStatic(track)
            unmockkStatic(SystemClock::class)
        }
    }

    private fun TestScope.tick(ms: Long) { advanceTimeBy(ms); runCurrent() }

    @Test fun residualDoesNotEndSupervision() = exercise { r ->
        r.c.maybeScheduleStallWatchdog()
        tick(14_999)
        assertEquals(0, r.controls)
        tick(1)
        assertEquals(1, r.controls)
        assertTrue("lost residual supervision at 15s", r.watchdog?.isActive == true)
        r.c.maybeScheduleStallWatchdog()
        tick(1_000)
        assertEquals(1, r.controls)
    }

    @Test fun exhaustionWithoutStateCallbackIsHandledOnce() = exercise { r ->
        r.c.maybeScheduleStallWatchdog()
        tick(15_999)
        r.reserve = 0
        r.total = 0
        tick(1)
        assertEquals(0, r.preparing)
        tick(35_000)
        assertEquals("drained at 16s, no new callback", 1, r.preparing)
        assertEquals(863_208L, r.c.playbackRecovery?.resumePosition)
        verify(exactly = 1) { r.player.stop() }
    }

    @Test fun healthyReturnBeforeThreshold() = exercise { r ->
        r.c.maybeScheduleStallWatchdog()
        tick(10_000)
        r.state = Player.STATE_READY
        tick(50_000)
        assertEquals(0, r.preparing)
        assertEquals(0, r.controls)
        assertFalse(r.watchdog?.isActive == true)
    }

    @Test fun partialRefillBeforeStopIsPreserved() = exercise { r ->
        r.reserve = 0
        r.total = 0
        r.c.maybeScheduleStallWatchdog()
        tick(16_000)
        r.reserve = 1
        r.total = 1
        tick(2_000)
        r.state = Player.STATE_READY
        tick(35_000)
        verify(exactly = 0) { r.player.stop() }
        assertEquals(0, r.preparing)
    }

    @Test fun offlineWaitIsVisibleAndFree() = exercise { r ->
        val connection = mockk<ConnectivityManager>()
        val callback = slot<ConnectivityManager.NetworkCallback>()
        every { r.h.context.getSystemService(ConnectivityManager::class.java) } returns connection
        every { r.h.context.getString(any()) } returns "offline"
        every { connection.activeNetwork } returns null
        every { connection.registerDefaultNetworkCallback(capture(callback)) } returns Unit
        every { connection.unregisterNetworkCallback(any<ConnectivityManager.NetworkCallback>()) } returns Unit
        assertTrue(r.h.fail(false, RejectedMediaResource.SEGMENT, status = 503))
        tick(120_000)
        assertEquals(0, r.c.playbackRecovery?.attempts)
        assertEquals("offline", r.h.state.value.loadingMessage)
        r.c.cancelPlaybackSourceRenewal()
        runCurrent()
        verify(exactly = 1) { connection.unregisterNetworkCallback(callback.captured) }
    }

    @Test fun spontaneousReturnAcrossBoundaries() {
        for (sec in listOf(16,18,21,23,28,32)) exercise { r ->
            r.reserve = 0
            r.total = 0
            r.c.maybeScheduleStallWatchdog()
            tick(sec * 1_000L)
            r.state = Player.STATE_READY
            tick(45_000)
            verify(exactly = 0) { r.player.stop() }
            assertEquals(0, r.preparing)
            assertFalse(r.h.state.value.isRenewingPlaybackSource)
        }
    }

    @Test fun refillAfterReferralVetoesStop() = exercise { r ->
        r.reserve = 0
        r.total = 0
        r.c.maybeScheduleStallWatchdog()
        tick(32_000)
        assertTrue(r.h.state.value.isRenewingPlaybackSource)
        r.reserve = 1
        tick(3_000)
        assertEquals(0, r.preparing)
        assertNull(r.c.playbackRecovery)
        verify(exactly = 0) { r.player.stop() }
    }

    @Test fun declinedSourceDoesNotGetAnInvisibleRetry() = exercise { r ->
        every { r.c.currentStreamUrl } returns "http://127.0.0.1/video.mp4"
        r.reserve = 0
        r.total = 0
        r.c.maybeScheduleStallWatchdog()
        tick(50_000)
        assertEquals(PlaybackWait.CHOICE, r.h.state.value.playbackWait)
        assertEquals(0, r.preparing)
        assertNull(r.c.playbackRecovery)
    }

    @Test fun invalidationsBeforeAndAfterHandoff() {
        val changes = listOf<(Run)->Unit>(
            { r -> r.c.newPlaybackCommand(replace=true) },
            { r -> r.c.newPlaybackCommand(seek=986_000) },
            { r -> every { r.c.currentEpisode } returns 7 },
            { r -> every { r.c.isInBackground } returns true },
            { r -> every { r.c.currentStreamUrl } returns "https://other.invalid/media" },
            { r -> every { r.c.playerSettingsDataStore.currentUsageOwner(r.c.usageScope) } returns false },
            { r -> every { r.c.userPausedManually } returns true },
            { r -> r.c.playbackHttpConsent.beginAttempt() },
            { r -> every { r.c.pendingPreviewSeekPosition } returns 999_000L },
            { r -> every { r.player.playerError } returns mockk() }
        )
        for (sec in listOf(14,32)) for (change in changes) exercise { r ->
            r.reserve = 0
            r.total = 0
            r.c.maybeScheduleStallWatchdog()
            tick(sec*1_000L)
            change(r)
            tick(40_000)
            assertEquals(0, r.preparing)
            verify(exactly = 0) { r.player.stop() }
        }
    }

    @Test fun spontaneousReturnDuringOfflineWaitUnregistersAndClearsNotice() = exercise { r ->
        val f = PlaybackNetworkRecoveryTest.Fixture()
        every { r.h.context.getSystemService(ConnectivityManager::class.java) } returns f.manager
        every { r.h.context.getString(any()) } returns "offline"
        r.reserve = 0
        r.total = 0
        r.c.maybeScheduleStallWatchdog()
        tick(37_000)
        assertTrue(r.h.state.value.waitingForNetwork)
        assertEquals(0, r.c.playbackRecovery?.attempts)
        r.state = Player.STATE_READY
        r.c.finishSpontaneousRefill()
        runCurrent()
        assertFalse(r.h.state.value.waitingForNetwork)
        assertFalse(r.h.state.value.showLoadingOverlay)
        assertNull(r.c.playbackRecovery)
        verify(exactly=1) { f.manager.unregisterNetworkCallback(f.callback.captured) }
        verify(exactly=0) { r.player.stop() }
    }

    @Test fun exhaustedVodCanShowSourcesWithoutSwitchAndOnlyManualRetryResumes() = exercise { r ->
        var terminal: FailedVod? = null
        every { r.c.failedVod } answers { terminal }
        every { r.c.failedVod = any() } answers { terminal = firstArg() }
        every { r.c.showSourcesPanel() } returns Unit
        every { r.c.presentTerminalPlaybackError(any(),any(),any(),any(),any()) } returns Unit
        assertTrue(r.h.fail(false, RejectedMediaResource.SEGMENT, status = 503))
        val pending = checkNotNull(r.c.playbackRecovery)
        repeat(5) { pending.nextAttempt() }
        r.c.endMediaRecovery(pending)
        val action = checkNotNull(terminal)
        assertEquals(PlaybackWait.FAILED,r.h.state.value.playbackWait)
        r.c.chooseFailedVod(action,true)
        tick(5_000)
        verify(exactly=1) { r.c.showSourcesPanel() }
        assertTrue(r.h.switches.isEmpty())
        assertEquals(0,r.preparing)
        r.c.chooseFailedVod(action,false)
        tick(2_000)
        assertEquals(1,r.preparing)
        assertEquals(42_000L,r.c.playbackRecovery?.resumePosition)
        assertSame(pending.session,r.c.playbackRecovery?.session)
        r.c.chooseFailedVod(action,false)
        tick(2_000)
        assertEquals(1,r.preparing)
    }

    @Test fun progressDuringPreparationVetoesSecondRebuild() = exercise { r ->
        r.reserve = 0
        r.total = 0
        every { r.player.prepare() } answers { r.preparing++; Unit }
        r.c.maybeScheduleStallWatchdog()
        tick(34_000)
        assertEquals(1, r.preparing)
        r.reserve = 1000
        r.total = 1000
        tick(40_000)
        assertEquals(PlaybackWait.CHOICE,r.h.state.value.playbackWait)
        assertNull(r.c.playbackRecovery)
        verify(exactly=1) { r.player.stop() }
        assertEquals(1, r.preparing)
    }
}
