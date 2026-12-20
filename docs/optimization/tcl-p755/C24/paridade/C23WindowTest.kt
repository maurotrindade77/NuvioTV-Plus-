package com.nuvio.tv.ui.screens.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.core.debrid.DirectDebridPlayableResult
import com.nuvio.tv.core.debrid.DirectDebridResolver
import com.nuvio.tv.core.network.followPlaybackRedirects
import com.nuvio.tv.data.local.DeviceLocalPlayerPreferences
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpModePreference
import com.nuvio.tv.data.local.PlaybackHttpModeState
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.repository.AddonSourceRenewal
import com.nuvio.tv.domain.repository.RejectedAddonSource
import com.nuvio.tv.domain.repository.StreamRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.net.InetAddress
import java.net.Proxy
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class C23WindowTest {
    @Test fun channel() = verifyFlow("channel",true,true)
    @Test fun otherCatalog() = verifyFlow("other",true,false)
    @Test fun noCatalog() = verifyFlow(null,true,false)
    @Test fun staticEnd() = verifyFlow("channel",false,false)

    private fun verifyFlow(type: String?, dynamic:Boolean, continuous:Boolean) = runTest {
        withMocks {
            val harness = Harness(this)
            val c = harness.controller
            val p = mockk<ExoPlayer>(relaxed = true)
            var pos = 4926L
            every { c._exoPlayer } returns p
            every { p.currentPosition } answers { pos }
            every { p.playbackState } returns Player.STATE_READY
            every { p.isPlaying } returns true
            every { p.isCurrentMediaItemLive } returns true
            every { p.isCurrentMediaItemDynamic } returns dynamic
            every { p.duration } returns 20020L
            every { p.currentTimeline.windowCount } returns 0
            val track = c.playbackRecoverySession.continuity
            assertTrue(LivePlaybackUiPolicy.isLivePlayback(true,type))
            track.observeWindow(1L,LivePlaybackUiPolicy.isLiveContentType(type),true,dynamic,20020L)
            assertEquals(continuous,track.continuousLive)
            assertTrue(harness.fail(true,RejectedMediaResource.SEGMENT))
            advanceTimeBy(1999)
            runCurrent()
            verify(exactly=0) { p.prepare() }
            advanceTimeBy(1)
            runCurrent()
            verify(exactly=1) { p.prepare() }
            verify(exactly=if(continuous) 1 else 0) { p.seekToDefaultPosition() }
            coVerify(exactly=0) { harness.repo.renewRejectedSource(any()) }
            c.onPlaybackRecoveryReady()
            c.scheduleStableProgressReset()
            runCurrent()
            val wait = if(continuous) 12000L else 5000L
            pos += wait
            advanceTimeBy(wait-1)
            runCurrent()
            assertTrue(c.playbackRecovery!=null)
            advanceTimeBy(1)
            runCurrent()
            assertTrue(c.playbackRecovery==null)
            println("WINDOW,$type,$dynamic,$continuous,$wait")
        }
    }

    private inline fun withMocks(block: () -> Unit) {
        val targets = arrayOf(
            "com.nuvio.tv.ui.screens.player.PlayerRuntimeControllerStreamsKt",
            "com.nuvio.tv.ui.screens.player.PlayerLoadingDiagnosticsKt",
            "com.nuvio.tv.ui.screens.player.PlayerRuntimeControllerErrorRecoveryKt",
        )
        mockkStatic(*targets)
        try { block() } finally { io.mockk.unmockkStatic(*targets) }
    }

    private class Harness(scope: CoroutineScope) {
        private val url = "https://fixtures.invalid/channel-a"
        val request = RejectedAddonSource(1, "series", "episode-3", 2, 3, "Addon", "installed", url)
        val next = Stream("Release", null, null, "https://fixtures.invalid/channel-b", null, null, null,
            null, null, "Addon", null, addonSourceKey = "installed")
        val state = MutableStateFlow(PlayerUiState(currentStreamName = "Release"))
        val switches = mutableListOf<Pair<Stream, RenewalResume?>>()
        val repo = mockk<StreamRepository>()
        val context = mockk<Context>(relaxed = true)
        private var pending: PlaybackRecoveryIncident? = null
        private var running: Job? = null
        val controller = mockk<PlayerRuntimeController>(relaxed = true)

        fun fail(live: Boolean, resource: RejectedMediaResource, paused: Boolean = false, status: Int = 404,
                 retryAfter: String? = null): Boolean {
            val error = mockk<PlaybackException>()
            every { error.cause } returns null
            // Media3 exposes these as Java fields, so supply the actual HTTP exception instead of mocking it.
            val rejected = androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException(
                status, "Fixture", null, retryAfter?.let { mapOf("Retry-After" to listOf(it)) }.orEmpty(),
                androidx.media3.datasource.DataSpec(mockk<android.net.Uri>()), byteArrayOf(),
            )
            return controller.handleNetworkPlaybackFailure(error, "fixture", 42_000L, live, paused, rejected, resource)
        }

        init {
            val consent = PlaybackHttpConsent().apply { beginAttempt() }
            val policy = MutableStateFlow(PlaybackHttpModeState(policy = PlaybackHttpPolicy(PlaybackHttpMode.ALLOW), reading = false))
            val preference = mockk<PlaybackHttpModePreference> { every { this@mockk.state } returns policy }
            val local = mockk<DeviceLocalPlayerPreferences> { every { playbackHttpMode } returns preference }
            val resolver = mockk<DirectDebridResolver>()
            coEvery { resolver.resolveToPlayableStream(next, 2, 3, forceRefresh = true) } returns DirectDebridPlayableResult.Success(next)
            every { context.getSystemService(ConnectivityManager::class.java) } returns null
            every { controller.context } returns context
            every { controller.scope } returns scope
            every { controller.streamRepository } returns repo
            every { controller.directDebridResolver } returns resolver
            every { controller.currentStreamUrl } returns url
            every { controller.currentAddonName } returns "Addon"
            every { controller.currentAddonSourceKey } returns "installed"
            every { controller.profileId } returns 1
            val owner = com.nuvio.tv.data.local.LiveSession().scope(1)
            every { controller.usageScope } returns owner
            every { controller.playerSettingsDataStore.currentUsageOwner(owner) } returns true
            var serial = 0L
            every { controller.commandSerial } answers { serial }
            every { controller.commandSerial = any() } answers { serial = firstArg() }
            every { controller._uiState } returns state
            every { controller.deviceLocalPlayerPreferences } returns local
            every { controller.playbackHttpConsent } returns consent
            every { controller.sourceRenewalBudget } returns SourceRenewalBudget()
            every { controller.playbackRecoverySession } returns PlaybackRecoverySession()
            every { controller.sourceRenewalJob } answers { running }
            every { controller.sourceRenewalJob = any() } answers { running = firstArg() }
            every { controller.playbackRecovery } answers { pending }
            every { controller.playbackRecovery = any() } answers { pending = firstArg() }
            every { controller.currentSourceStreamsRequest() } returns SourceStreamsRequest("series", "episode-3", 2, 3)
            every { controller.recordLoadingDiagnosticEvent(any(), any(), any(), any()) } returns Unit
            every { controller.cancelStableProgressReset() } returns Unit
            every { controller.showRecoveryOverlay() } returns Unit
            every { controller.switchToSourceStream(any(), any()) } answers { switches += arg<Stream>(1) to arg<RenewalResume?>(2) }
        }
    }
}
