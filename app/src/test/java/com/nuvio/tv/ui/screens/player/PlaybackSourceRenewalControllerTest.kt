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

    @Test fun c22OwnerAndCommandGuardLateRenewal() = runTest {
        withMocks {
            for (change in listOf("account","back","forward","source","pause","frame")) {
                val h = Harness(this)
                val c = h.controller
                val started = CompletableDeferred<Unit>()
                val resume = CompletableDeferred<Unit>()
                coEvery { h.repo.renewRejectedSource(h.request) } coAnswers {
                    started.complete(Unit)
                    resume.await()
                    AddonSourceRenewal(listOf(h.next))
                }
                assertTrue(h.fail(false,RejectedMediaResource.MANIFEST))
                advanceTimeBy(2001)
                assertTrue(started.isCompleted)
                when (change) {
                    "account" -> every { c.playerSettingsDataStore.currentUsageOwner(any()) } returns false
                    "back" -> c.newPlaybackCommand(seek=90000L)
                    "forward" -> c.newPlaybackCommand(seek=150000L)
                    "source" -> c.newPlaybackCommand(replace=true)
                    "pause" -> c.playbackRecovery!!.paused = true
                    "frame" -> every { c._exoPlayer } returns mockk<ExoPlayer>(relaxed=true)
                }
                resume.complete(Unit)
                runCurrent()
                assertTrue(change,h.switches.isEmpty())
                c.cancelPlaybackSourceRenewal()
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

    @Test fun `VOD warning end renews at the most recent legitimate position and suppresses completion`() = runTest {
        withMocks {
            val harness = Harness(this)
            val continuity = harness.controller.playbackRecoverySession.continuity
            val completed = mutableListOf<Long>()
            val warning = 8_000L
            val fullEpisode = 900_000L
            fun dispatch(duration: Long, recognizedVod: Boolean = true) {
                val handled = continuity.dispatchEnd(Player.STATE_ENDED, channel = false, knownVod = recognizedVod,
                    live = false, dynamic = false, durationMs = duration, onUnexpected = harness.controller::handleUnexpectedPlaybackEnd)
                if (!handled && shouldTreatAsNaturalPlaybackCompletion(true, false, duration)) completed += duration
            }

            dispatch(warning)
            assertTrue(completed.isEmpty())
            continuity.observeVod(fullEpisode, 50_000L)
            continuity.observeVod(fullEpisode, 31_000L)
            dispatch(warning, recognizedVod = false)
            assertEquals(null, harness.controller.playbackRecovery)
            dispatch(fullEpisode)
            assertEquals(listOf(fullEpisode), completed)
            coEvery { harness.repo.renewRejectedSource(harness.request) } returns AddonSourceRenewal(listOf(harness.next))
            dispatch(warning)
            advanceTimeBy(2_000L)
            runCurrent()
            assertEquals(listOf(harness.next to RenewalResume(31_000L, false)), harness.switches)
            assertEquals(listOf(fullEpisode), completed)
            assertFalse(harness.state.value.playbackEnded)
            coVerify(exactly = 1) { harness.repo.renewRejectedSource(harness.request) }
            harness.controller.cancelPlaybackSourceRenewal()
        }
    }

    @Test fun `silent buffering waits through intentional inactivity and cancels when media advances`() = runTest {
        mockkStatic(SystemClock::class)
        every { SystemClock.elapsedRealtime() } answers { testScheduler.currentTime }
        try {
            withMocks {
                val harness = Harness(this)
                val controller = harness.controller
                val player = mockk<ExoPlayer>(relaxed = true)
                var watchdog: Job? = null
                var rendered = false
                var paused = false
                var preview: Long? = null
                var seekAt: Long? = null
                var playbackState = Player.STATE_BUFFERING
                var position = 4_000L
                every { controller._exoPlayer } returns player
                every { controller.stallWatchdogJob } answers { watchdog }
                every { controller.stallWatchdogJob = any() } answers { watchdog = firstArg() }
                every { controller.hasRenderedFirstFrame } answers { rendered }
                every { controller.userPausedManually } answers { paused }
                every { controller.pendingPreviewSeekPosition } answers { preview }
                every { controller.lastExoSeekAtMs } answers { seekAt }
                every { player.playbackState } answers { playbackState }
                every { player.currentPosition } answers { position }
                every { player.bufferedPosition } answers { position }
                every { player.duration } returns C.TIME_UNSET
                every { player.playerError } returns null // Relaxed MockK otherwise synthesizes a fatal ExoPlaybackException.
                every { player.playWhenReady } returns true
                every { player.isPlaying } answers { playbackState == Player.STATE_READY }
                every { player.prepare() } answers { controller.onPlaybackRecoveryReady() }

                controller.maybeScheduleStallWatchdog()
                assertEquals(null, watchdog)
                rendered = true
                paused = true
                controller.maybeScheduleStallWatchdog()
                advanceTimeBy(20_000L)
                assertEquals(null, controller.playbackRecovery)
                paused = false
                preview = 12_000L
                advanceTimeBy(20_000L)
                assertEquals(null, controller.playbackRecovery)
                preview = null
                seekAt = testScheduler.currentTime
                advanceTimeBy(15_000L)
                assertEquals(null, controller.playbackRecovery)
                advanceTimeBy(15_000L)
                runCurrent()
                assertTrue(harness.state.value.isRenewingPlaybackSource)
                position += 250L
                playbackState = Player.STATE_READY
                advanceTimeBy(2_000L)
                runCurrent()
                assertFalse(harness.state.value.isRenewingPlaybackSource)
                verify(exactly = 0) { player.prepare() }

                playbackState = Player.STATE_BUFFERING
                controller.maybeScheduleStallWatchdog()
                advanceTimeBy(17_000L)
                runCurrent()
                verify(exactly = 1) { player.stop() }
                verify(exactly = 1) { player.prepare() }
                coVerify(exactly = 0) { harness.repo.renewRejectedSource(any()) }
                controller.cancelPlaybackSourceRenewal()
                controller.cancelStallWatchdog()
            }
        } finally {
            unmockkStatic(SystemClock::class)
        }
    }

    @Test fun `429 and 503 keep Retry After while validated Wi-Fi returns and retry is pressed`() = runTest {
        mockkStatic(SystemClock::class)
        every { SystemClock.elapsedRealtime() } answers { testScheduler.currentTime }
        try {
            withMocks {
                for (status in listOf(429, 503)) {
                    val harness = Harness(this)
                    val controller = harness.controller
                    val player = mockk<ExoPlayer>(relaxed = true)
                    val wifi = mockk<Network>()
                    val capabilities = mockk<NetworkCapabilities>()
                    val connection = mockk<ConnectivityManager>()
                    var active: Network? = null
                    every { harness.context.getSystemService(ConnectivityManager::class.java) } returns connection
                    every { connection.activeNetwork } answers { active }
                    every { connection.getNetworkCapabilities(wifi) } returns capabilities
                    every { capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } returns true
                    every { controller._exoPlayer } returns player
                    every { player.prepare() } answers { controller.onPlaybackRecoveryReady() }
                    assertTrue(harness.fail(true, RejectedMediaResource.MANIFEST, status = status, retryAfter = "6"))
                    advanceTimeBy(3_000L)
                    active = wifi
                    repeat(6) { controller.retryPlaybackNotFound() }
                    advanceTimeBy(2_999L)
                    runCurrent()
                    verify(exactly = 0) { player.prepare() }
                    advanceTimeBy(1L)
                    runCurrent()
                    verify(exactly = 1) { player.prepare() }
                    coVerify(exactly = 0) { harness.repo.renewRejectedSource(any()) }
                    controller.cancelPlaybackSourceRenewal()
                }
            }
        } finally {
            unmockkStatic(SystemClock::class)
        }
    }

    internal inline fun withMocks(block: () -> Unit) {
        val targets = arrayOf(
            "com.nuvio.tv.ui.screens.player.PlayerRuntimeControllerStreamsKt",
            "com.nuvio.tv.ui.screens.player.PlayerLoadingDiagnosticsKt",
            "com.nuvio.tv.ui.screens.player.PlayerRuntimeControllerErrorRecoveryKt",
        )
        mockkStatic(*targets)
        try { block() } finally { io.mockk.unmockkStatic(*targets) }
    }

    internal class Harness(scope: CoroutineScope) {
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
