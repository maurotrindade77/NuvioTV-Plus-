package com.nuvio.tv.ui.screens.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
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
class PlaybackNetworkRecoveryTest {
    @Test fun reconnectWaitsForValidationAndIgnoresCallbacksForThePreviousNetwork() = runTest {
        val fixture = Fixture()
        val result = async { awaitPlaybackNetwork(fixture.context, false) }
        runCurrent()
        assertFalse(result.isCompleted)
        val lostNetwork = mockk<Network>()
        fixture.callback.captured.onAvailable(lostNetwork)
        runCurrent()
        assertFalse(result.isCompleted)

        fixture.active = fixture.wifi
        fixture.callback.captured.onAvailable(fixture.wifi)
        advanceTimeBy(3_000)
        fixture.callback.captured.onLost(lostNetwork)
        runCurrent()
        assertFalse(result.isCompleted)

        fixture.validated = true
        fixture.callback.captured.onCapabilitiesChanged(fixture.wifi, fixture.capabilities)
        runCurrent()
        assertSame(fixture.wifi, result.await())
        verify(exactly = 1) { fixture.manager.unregisterNetworkCallback(fixture.callback.captured) }
    }

    @Test fun unvalidatedWifiGetsABoundedOpportunityAndCancellationUnregisters() = runTest {
        val fixture = Fixture()
        fixture.active = fixture.wifi
        val result = async { awaitPlaybackNetwork(fixture.context, false) }
        advanceTimeBy(9_999)
        assertFalse(result.isCompleted)
        advanceTimeBy(1)
        runCurrent()
        assertSame(fixture.wifi, result.await())

        fixture.active = null
        val waiting = async { awaitPlaybackNetwork(fixture.context, false) }
        runCurrent()
        val callback = fixture.callback.captured
        waiting.cancelAndJoin()
        verify(exactly = 1) { fixture.manager.unregisterNetworkCallback(callback) }
    }

    internal class Fixture {
        val wifi = mockk<Network>()
        var active: Network? = null
        var validated = false
        val capabilities = mockk<NetworkCapabilities>()
        val callback = slot<ConnectivityManager.NetworkCallback>()
        val manager = mockk<ConnectivityManager>()
        val context = mockk<Context>()

        init {
            every { context.getSystemService(ConnectivityManager::class.java) } returns manager
            every { manager.activeNetwork } answers { active }
            every { manager.getNetworkCapabilities(wifi) } returns capabilities
            every { capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } answers { validated }
            every { manager.registerDefaultNetworkCallback(capture(callback)) } returns Unit
            every { manager.unregisterNetworkCallback(any<ConnectivityManager.NetworkCallback>()) } returns Unit
        }
    }
}
