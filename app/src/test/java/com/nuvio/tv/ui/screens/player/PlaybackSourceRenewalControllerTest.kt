package com.nuvio.tv.ui.screens.player

import android.content.Context
import android.net.ConnectivityManager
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
class PlaybackSourceRenewalControllerTest {
    @Test fun `manifest renewal keeps the selected episode and position after the reconnect delay`() = runTest {
        withMocks {
            for (live in listOf(false, true)) {
                val harness = Harness(this)
                coEvery { harness.repo.renewRejectedSource(harness.request) } returns AddonSourceRenewal(listOf(harness.next))
                assertTrue(harness.fail(live, RejectedMediaResource.MANIFEST, paused = true))
                advanceTimeBy(2_000)
                runCurrent()
                coVerify(exactly = 0) { harness.repo.renewRejectedSource(any()) }
                harness.controller.playbackRecovery!!.paused = false
                harness.controller.retryPlaybackNotFound()
                advanceTimeBy(1_999)
                assertTrue(harness.switches.isEmpty())
                advanceTimeBy(1)
                runCurrent()
                assertEquals(listOf(harness.next to RenewalResume(if (live) null else 42_000L, false)), harness.switches)
                coVerify(exactly = 1) { harness.repo.renewRejectedSource(harness.request) }
                harness.controller.cancelPlaybackSourceRenewal()
            }
        }
    }

    @Test fun `duplicate errors and retries share one lookup and cancellation closes it`() = runTest {
        withMocks {
            val harness = Harness(this)
            val started = CompletableDeferred<Unit>()
            val closed = CompletableDeferred<Unit>()
            coEvery { harness.repo.renewRejectedSource(harness.request) } coAnswers {
                started.complete(Unit)
                try { awaitCancellation() } finally { closed.complete(Unit) }
            }
            repeat(5) { harness.fail(true, RejectedMediaResource.MANIFEST) }
            repeat(5) { harness.controller.retryPlaybackNotFound() }
            advanceTimeBy(2_000)
            runCurrent()
            assertTrue(started.isCompleted)
            assertTrue(harness.state.value.isRenewingPlaybackSource)
            repeat(5) { harness.controller.retryPlaybackNotFound() }
            harness.controller.cancelPlaybackSourceRenewal()
            runCurrent()
            assertTrue(closed.isCompleted)
            assertFalse(harness.state.value.isRenewingPlaybackSource)
            assertTrue(harness.switches.isEmpty())
            coVerify(exactly = 1) { harness.repo.renewRejectedSource(harness.request) }
        }
    }

    @Test fun `segment rejection first retries the media item without a lookup after user pauses`() = runTest {
        withMocks {
            val harness = Harness(this)
            val player = mockk<ExoPlayer>(relaxed = true)
            every { harness.controller._exoPlayer } returns player
            assertTrue(harness.fail(false, RejectedMediaResource.SEGMENT))
            advanceTimeBy(1_500)
            harness.controller.playbackRecovery!!.paused = true
            advanceTimeBy(500)
            runCurrent()
            verify(exactly = 0) { player.prepare() }
            harness.controller.playbackRecovery!!.paused = false
            harness.controller.retryPlaybackNotFound()
            advanceTimeBy(2_000)
            runCurrent()
            verify(exactly = 1) { player.prepare() }
            verify { player.playWhenReady = true }
            coVerify(exactly = 0) { harness.repo.renewRejectedSource(any()) }
            harness.controller.onPlaybackRecoveryReady()
            assertTrue(harness.state.value.isRenewingPlaybackSource)
            assertEquals(1, harness.controller.playbackRecovery?.attempts)
            harness.controller.cancelPlaybackSourceRenewal()
        }
    }

    @Test fun `a signed segment can renew after the same media item fails again`() = runTest {
        withMocks {
            val harness = Harness(this)
            val player = mockk<ExoPlayer>(relaxed = true)
            every { harness.controller._exoPlayer } returns player
            every { harness.controller.linkCacheSourceUrl } returns harness.request.url
            coEvery { harness.repo.renewRejectedSource(harness.request) } returns AddonSourceRenewal(listOf(harness.next))
            assertTrue(harness.fail(false, RejectedMediaResource.SEGMENT))
            advanceTimeBy(2_000)
            runCurrent()
            verify(exactly = 1) { player.prepare() }
            coVerify(exactly = 0) { harness.repo.renewRejectedSource(any()) }
            assertTrue(harness.fail(false, RejectedMediaResource.SEGMENT))
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(listOf(harness.next to RenewalResume(42_000L, false)), harness.switches)
            harness.controller.cancelPlaybackSourceRenewal()
        }
    }

    @Test fun `three HTTP segment failures reopen media after confirmed progress without source lookups`() = runTest {
        withMocks {
            MockWebServer().use { server ->
                val segment = checkNotNull(javaClass.getResourceAsStream("/playback-redirect-segment.ts")).use { it.readBytes() }
                val address = server.url("/video.ts").newBuilder().host("media.fixture.invalid").build()
                val client = OkHttpClient.Builder()
                    .dns { listOf(InetAddress.getByName("127.0.0.1")) }
                    .proxy(Proxy.NO_PROXY)
                    .followPlaybackRedirects()
                    .build()
                val mediaRequest = Request.Builder().url(address).build()
                val harness = Harness(this)
                val player = mockk<ExoPlayer>(relaxed = true)
                var position = 42_000L
                every { harness.controller.currentStreamUrl } returns address.toString()
                every { harness.controller._exoPlayer } returns player
                every { player.currentPosition } answers { position }
                every { player.playbackState } returns Player.STATE_READY
                every { player.isPlaying } returns true
                every { player.prepare() } answers {
                    client.newCall(mediaRequest).execute().use { response ->
                        assertEquals(200, response.code)
                        assertArrayEquals(segment, response.body!!.bytes())
                    }
                    harness.controller.onPlaybackRecoveryReady()
                }
                repeat(3) { incident ->
                    server.enqueue(MockResponse().setResponseCode(404))
                    server.enqueue(MockResponse().setBody(Buffer().write(segment)))
                    client.newCall(mediaRequest).execute().use { response ->
                        assertEquals(404, response.code)
                        assertTrue(harness.fail(false, RejectedMediaResource.SEGMENT))
                    }
                    advanceTimeBy(1_999)
                    assertEquals(2 * incident + 1, server.requestCount)
                    advanceTimeBy(1)
                    runCurrent()
                    assertEquals(2 * (incident + 1), server.requestCount)
                    assertEquals(1, harness.controller.playbackRecovery?.attempts)
                    harness.controller.scheduleStableProgressReset()
                    position += 5_000L
                    advanceTimeBy(5_000)
                    runCurrent()
                    assertEquals(null, harness.controller.playbackRecovery)
                }
                verify(exactly = 3) { player.prepare() }
                coVerify(exactly = 0) { harness.repo.renewRejectedSource(any()) }
            }
        }
    }

    @Test fun `unexpected channel ends reuse one directed lookup budget across incidents`() = runTest {
        mockkStatic(android.os.SystemClock::class)
        every { android.os.SystemClock.elapsedRealtime() } answers { testScheduler.currentTime }
        try {
            withMocks {
                val harness = Harness(this)
                coEvery { harness.repo.renewRejectedSource(harness.request) } returns AddonSourceRenewal(listOf(harness.next))
                val reason = PlaybackSourceContinuity.UnexpectedEnd.LIVE
                repeat(4) { harness.controller.handleUnexpectedPlaybackEnd(reason) }
                advanceTimeBy(2_000)
                runCurrent()
                assertEquals(listOf(harness.next to RenewalResume(null, false)), harness.switches)
                coVerify(exactly = 1) { harness.repo.renewRejectedSource(harness.request) }
                harness.controller.onPlaybackRecoveryReady()
                harness.controller.cancelPlaybackSourceRenewal()
                harness.controller.handleUnexpectedPlaybackEnd(reason)
                advanceTimeBy(59_999)
                runCurrent()
                coVerify(exactly = 1) { harness.repo.renewRejectedSource(harness.request) }
                harness.controller.cancelPlaybackSourceRenewal()
            }
        } finally {
            io.mockk.unmockkStatic(android.os.SystemClock::class)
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
        private var pending: PlaybackRecoveryIncident? = null
        private var running: Job? = null
        val controller = mockk<PlayerRuntimeController>(relaxed = true)

        fun fail(live: Boolean, resource: RejectedMediaResource, paused: Boolean = false): Boolean {
            val error = mockk<PlaybackException>()
            every { error.cause } returns null
            // Media3 exposes these as Java fields, so supply the actual HTTP exception instead of mocking it.
            val rejected = androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException(
                404, "Not found", null, emptyMap(),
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
            val context = mockk<Context>(relaxed = true)
            every { context.getSystemService(ConnectivityManager::class.java) } returns null
            every { controller.context } returns context
            every { controller.scope } returns scope
            every { controller.streamRepository } returns repo
            every { controller.directDebridResolver } returns resolver
            every { controller.currentStreamUrl } returns url
            every { controller.currentAddonName } returns "Addon"
            every { controller.currentAddonSourceKey } returns "installed"
            every { controller.profileId } returns 1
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
