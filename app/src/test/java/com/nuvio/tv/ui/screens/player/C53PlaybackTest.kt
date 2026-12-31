package com.nuvio.tv.ui.screens.player

import android.net.ConnectivityManager
import android.net.Network
import com.nuvio.tv.ui.screens.player.PlaybackNetworkRecoveryTest.Fixture
import io.mockk.every
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class C53PlaybackTest {
    @Test fun snapshotCannotCrashThePlayerOnTransientSystemFailure() {
        val f = Fixture()
        every { f.manager.activeNetwork } throws IllegalStateException("temporarily unavailable")
        assertNull(currentPlaybackNetwork(f.context))
        every { f.manager.activeNetwork } returns f.wifi
        assertSame(f.wifi, currentPlaybackNetwork(f.context))
    }

    @Test fun snapshotPropagatesCancellation() {
        val f = Fixture()
        every { f.manager.activeNetwork } throws CancellationException()
        assertThrows(CancellationException::class.java) { currentPlaybackNetwork(f.context) }
    }

    @Test fun unavailableInitialSnapshotDoesNotImmediatelyReopenWhileOffline() = runTest {
        val f = Fixture()
        var reads = 0
        every { f.manager.activeNetwork } answers {
            if (++reads == 1) throw IllegalStateException("service restarting")
            f.active
        }
        val waiting = async { awaitPlaybackNetwork(f.context, false) }
        advanceTimeBy(6_001)
        assertFalse(waiting.isCompleted)
        f.active = f.wifi
        f.validated = true
        f.callback.captured.onAvailable(f.wifi)
        runCurrent()
        assertSame(f.wifi, waiting.await())
        verify(exactly = 1) { f.manager.unregisterNetworkCallback(f.callback.captured) }
    }

    @Test fun missedSignalAndFailedReadDoNotSpendAnOfflineRetry() = runTest {
        val f = Fixture()
        var reads = 0
        every { f.manager.activeNetwork } answers {
            if (++reads == 3) throw IllegalStateException("service restarting")
            f.active
        }
        val notices = mutableListOf<Boolean>()
        val waiting = async { awaitPlaybackNetwork(f.context, false) { notices += it } }
        advanceTimeBy(8_001)
        assertFalse(waiting.isCompleted)
        f.active = f.wifi
        f.validated = true
        advanceTimeBy(2_000)
        assertTrue(waiting.isCompleted)
        assertSame(f.wifi, waiting.await())
        assertEquals(listOf(false), notices)
        verify(exactly = 1) { f.manager.registerDefaultNetworkCallback(any()) }
        verify(exactly = 1) { f.manager.unregisterNetworkCallback(f.callback.captured) }
    }

    @Test fun failedCapabilitiesAreRecheckedOnCurrentRouteNotStaleWifi() = runTest {
        val f = Fixture()
        val other = io.mockk.mockk<Network>()
        every { f.manager.getNetworkCapabilities(f.wifi) } throws IllegalStateException("route removed")
        every { f.manager.getNetworkCapabilities(other) } returns f.capabilities
        val waiting = async { awaitPlaybackNetwork(f.context, false) }
        runCurrent()
        f.active = f.wifi
        f.callback.captured.onAvailable(f.wifi)
        runCurrent()
        assertFalse(waiting.isCompleted)
        f.active = other
        f.validated = true
        advanceTimeBy(2_001)
        assertTrue(waiting.isCompleted)
        assertSame(other, waiting.await())
    }

    @Test fun pauseDuringFailedNetworkReadCancelsTheRecheck() = runTest {
        val f = Fixture()
        val waiting = async { awaitPlaybackNetwork(f.context, false) }
        runCurrent()
        var reads = 0
        every { f.manager.activeNetwork } answers { reads++; throw IllegalStateException() }
        advanceTimeBy(2_001)
        assertFalse(waiting.isCompleted)
        waiting.cancelAndJoin()
        advanceTimeBy(60_000)
        assertEquals(1, reads)
        verify(exactly = 1) { f.manager.unregisterNetworkCallback(f.callback.captured) }
    }

    @Test fun deniedPermissionKeepsOriginalNoMonitorBehavior() = runTest {
        val f = Fixture()
        every { f.manager.activeNetwork } throws SecurityException()
        assertNull(awaitPlaybackNetwork(f.context, false))
        verify(exactly = 1) { f.manager.activeNetwork }
        verify(exactly = 0) { f.manager.registerDefaultNetworkCallback(any()) }
    }
}
