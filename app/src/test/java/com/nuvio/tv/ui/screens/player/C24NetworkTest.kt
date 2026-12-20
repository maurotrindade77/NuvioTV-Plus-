package com.nuvio.tv.ui.screens.player

import android.net.ConnectivityManager
import android.net.Network
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.domain.repository.AddonSourceRenewal
import com.nuvio.tv.ui.screens.player.PlaybackNetworkRecoveryTest.Fixture
import com.nuvio.tv.ui.screens.player.PlaybackSourceRenewalControllerTest.Harness
import io.mockk.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class C24NetworkTest {
    @Test fun lateReturnAndNoticesAreCancellable() = runTest {
        val f = Fixture()
        val states = mutableListOf<Boolean>()
        val waiting = async { awaitPlaybackNetwork(f.context,false) { states.add(it) } }
        advanceTimeBy(120000L)
        f.active = f.wifi
        f.callback.captured.onAvailable(f.wifi)
        advanceTimeBy(9999L)
        f.active = null
        f.callback.captured.onLost(f.wifi)
        runCurrent()
        assertEquals(listOf(false,true,false), states)
        assertFalse(waiting.isCompleted)
        waiting.cancelAndJoin()
        verify(exactly=1) { f.manager.unregisterNetworkCallback(f.callback.captured) }
    }

    @Test fun lostNetworkWithoutCallbackCannotEscapeValidationDelay() = runTest {
        val f = Fixture()
        f.active = f.wifi
        val waiting = async { awaitPlaybackNetwork(f.context,false) }
        advanceTimeBy(9000)
        f.active = null
        advanceTimeBy(5000)
        assertFalse(waiting.isCompleted)
        f.validated = true
        f.active = f.wifi
        f.callback.captured.onAvailable(f.wifi)
        assertSame(f.wifi, waiting.await())
        verify(exactly=1) { f.manager.unregisterNetworkCallback(f.callback.captured) }
    }

    @Test fun localNetworkDoesNotWaitForInternet() = runTest {
        val f = Fixture()
        f.active = f.wifi
        assertSame(f.wifi,awaitPlaybackNetwork(f.context,true) { fail() })
        verify(exactly=0) { f.manager.registerDefaultNetworkCallback(any()) }
    }

    @Test fun staleLookupCannotSwitchSourceAfterNetworkChange() = runTest {
        PlaybackSourceRenewalControllerTest().withMocks {
            val h = Harness(this)
            val f = Fixture()
            val player = mockk<ExoPlayer>(relaxed=true)
            every { h.controller._exoPlayer } returns player
            every { h.context.getSystemService(ConnectivityManager::class.java) } returns f.manager
            f.validated = true
            f.active = f.wifi
            coEvery { h.repo.renewRejectedSource(h.request) } coAnswers {
                delay(1000)
                AddonSourceRenewal(listOf(h.next))
            }
            assertTrue(h.fail(false,RejectedMediaResource.MANIFEST))
            advanceTimeBy(2500)
            f.active = mockk<Network>()
            advanceTimeBy(1000)
            coVerify(exactly=1) { h.repo.renewRejectedSource(h.request) }
            assertTrue(h.switches.isEmpty())
            verify(exactly=0) { player.prepare() }
            h.controller.cancelPlaybackSourceRenewal()
        }
    }
}
