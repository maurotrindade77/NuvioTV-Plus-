package com.nuvio.tv.ui.screens.player

import android.net.ConnectivityManager
import android.net.Network
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.ui.screens.player.PlaybackNetworkRecoveryTest.Fixture
import com.nuvio.tv.ui.screens.player.PlaybackSourceRenewalControllerTest.Harness
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class C52PlaybackTest {
    @Test fun missedReconnectResumesWithoutAnotherNetworkEvent() = runTest {
        val f = Fixture()
        val notices = mutableListOf<Boolean>()
        val wait = async { awaitPlaybackNetwork(f.context, false) { notices.add(it) } }
        advanceTimeBy(6_001)
        f.active = f.wifi
        f.validated = true
        advanceTimeBy(2_000)
        assertTrue(wait.isCompleted)
        assertSame(f.wifi, wait.await())
        assertEquals(listOf(false), notices)
        verify(exactly = 1) { f.manager.unregisterNetworkCallback(f.callback.captured) }
    }

    @Test fun silentValidationDoesNotSpendTheWholeLocalNetworkGracePeriod() = runTest {
        val f = Fixture()
        f.active = f.wifi
        val wait = async { awaitPlaybackNetwork(f.context, false) }
        advanceTimeBy(1_000)
        f.validated = true
        advanceTimeBy(1_001)
        assertTrue(wait.isCompleted)
        assertSame(f.wifi, wait.await())
    }

    @Test fun callbackQuotaDoesNotSpendRetriesOrRequireAnotherRegistration() = runTest {
        val f = Fixture()
        every { f.manager.registerDefaultNetworkCallback(any()) } throws RuntimeException("quota")
        val wait = async { awaitPlaybackNetwork(f.context, false) }
        advanceTimeBy(60_001)
        assertFalse(wait.isCompleted)
        f.active = f.wifi
        f.validated = true
        advanceTimeBy(2_000)
        assertTrue(wait.isCompleted)
        assertSame(f.wifi, wait.await())
        verify(exactly = 1) { f.manager.registerDefaultNetworkCallback(any()) }
        verify(exactly = 0) { f.manager.unregisterNetworkCallback(any<ConnectivityManager.NetworkCallback>()) }
    }

    @Test fun duplicateSignalsDoNotResetGraceAndSilentHandoffGetsOwnGrace() = runTest {
        val f = Fixture()
        val second = mockk<Network>()
        every { f.manager.getNetworkCapabilities(second) } returns f.capabilities
        f.active = f.wifi
        val wait = async { awaitPlaybackNetwork(f.context, false) }
        advanceTimeBy(7_999)
        f.active = second
        advanceTimeBy(1)
        runCurrent()
        repeat(9) {
            f.callback.captured.onAvailable(f.wifi)
            advanceTimeBy(1_000)
        }
        assertFalse(wait.isCompleted)
        advanceTimeBy(1_000)
        runCurrent()
        assertTrue(wait.isCompleted)
        assertSame(second, wait.await())
    }

    @Test fun cancellationStopsFallbackReadsWhenRegistrationWasRefused() = runTest {
        val f = Fixture()
        every { f.manager.registerDefaultNetworkCallback(any()) } throws IllegalStateException("quota")
        var reads = 0
        every { f.manager.activeNetwork } answers { reads++; f.active }
        var continued = false
        val wait = async {
            awaitPlaybackNetwork(f.context, false)
            continued = true
        }
        advanceTimeBy(4_500)
        wait.cancelAndJoin()
        val stopped = reads
        advanceTimeBy(60_000)
        assertEquals(4, stopped) // Before/after registration, then two local checks.
        assertEquals(stopped, reads)
        assertFalse(continued)
    }

    @Test fun validConnectionHasNoCallbackAndNoPeriodicWork() = runTest {
        val f = Fixture()
        f.active = f.wifi
        f.validated = true
        assertSame(f.wifi, awaitPlaybackNetwork(f.context, false) { fail() })
        advanceTimeBy(60_000)
        verify(exactly = 1) { f.manager.activeNetwork }
        verify(exactly = 0) { f.manager.registerDefaultNetworkCallback(any()) }
    }

    @Test fun stalledVodKeepsItsTargetAndNeverRetriesOfflineWhenCallbacksAreExhausted() = runTest {
        PlaybackSourceRenewalControllerTest().withMocks {
            val h = Harness(this)
            val f = Fixture()
            val player = mockk<ExoPlayer>(relaxed = true)
            every { h.controller._exoPlayer } returns player
            every { h.context.getSystemService(ConnectivityManager::class.java) } returns f.manager
            every { f.manager.registerDefaultNetworkCallback(any()) } throws IllegalStateException("quota")
            every { player.prepare() } answers { h.controller.onPlaybackRecoveryReady() }
            assertTrue(h.fail(false, RejectedMediaResource.ENTRY, status = 503))
            advanceTimeBy(60_001)
            assertTrue(h.state.value.waitingForNetwork)
            assertEquals(0, h.controller.playbackRecovery?.attempts)
            assertEquals(42_000L, h.controller.playbackRecovery?.resumePosition)
            verify(exactly = 0) { player.prepare() }
            f.active = f.wifi
            f.validated = true
            advanceTimeBy(2_000)
            assertFalse(h.state.value.waitingForNetwork)
            assertEquals(42_000L, h.controller.playbackRecovery?.resumePosition)
            verify(exactly = 1) { player.prepare() }
            coVerify(exactly = 0) { h.repo.renewRejectedSource(any()) }
            h.controller.cancelPlaybackSourceRenewal()
        }
    }

    @Test fun pauseDuringNetworkWaitCancelsTheWakeupAndPreservesResumePosition() = runTest {
        PlaybackSourceRenewalControllerTest().withMocks {
            val h = Harness(this)
            val f = Fixture()
            val player = mockk<ExoPlayer>(relaxed = true)
            every { h.controller._exoPlayer } returns player
            every { h.context.getSystemService(ConnectivityManager::class.java) } returns f.manager
            every { player.prepare() } answers { h.controller.onPlaybackRecoveryReady() }
            assertTrue(h.fail(false, RejectedMediaResource.ENTRY, status = 503))
            advanceTimeBy(2_001)
            assertTrue(h.state.value.waitingForNetwork)
            val incident = checkNotNull(h.controller.playbackRecovery)
            h.controller.newPlaybackCommand()
            incident.paused = true
            runCurrent()
            f.active = f.wifi
            f.validated = true
            f.callback.captured.onAvailable(f.wifi)
            advanceTimeBy(60_000)
            assertEquals(42_000L, incident.resumePosition)
            assertEquals(0, incident.attempts)
            verify(exactly = 1) { f.manager.unregisterNetworkCallback(f.callback.captured) }
            verify(exactly = 0) { player.prepare() }
            incident.paused = false
            h.controller.retryPlaybackNotFound()
            advanceTimeBy(2_001)
            verify(exactly = 1) { player.prepare() }
            assertEquals(42_000L, incident.resumePosition)
            h.controller.cancelPlaybackSourceRenewal()
        }
    }
}
