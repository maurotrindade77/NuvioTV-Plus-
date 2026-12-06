package com.nuvio.tv.ui.screens.player

import android.content.Context
import com.nuvio.tv.core.debrid.DirectDebridPlayableResult
import com.nuvio.tv.core.debrid.DirectDebridResolver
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackSourceRenewalControllerTest {
    @Test fun `manifest renewal hands the same episode to the replacement with VOD or live position rules`() = runTest {
        withMocks {
            for (live in listOf(false, true)) {
                val harness = Harness(this)
                coEvery { harness.repo.renewRejectedSource(harness.request) } returns AddonSourceRenewal(listOf(harness.next))
                assertTrue(harness.controller.handlePlaybackNotFound(RejectedMediaResource.MANIFEST, paused = true,
                    position = 42_000L, live = live))
                runCurrent()
                assertEquals(listOf(harness.next to RenewalResume(if (live) null else 42_000L, true)), harness.switches)
                coVerify(exactly = 1) { harness.repo.renewRejectedSource(harness.request) }
            }
        }
    }

    @Test fun `repeated retry shares one operation and cancellation prevents a subsequent source switch`() = runTest {
        withMocks {
            val harness = Harness(this)
            val started = CompletableDeferred<Unit>()
            val closed = CompletableDeferred<Unit>()
            coEvery { harness.repo.renewRejectedSource(harness.request) } returns AddonSourceRenewal()
            harness.controller.handlePlaybackNotFound(RejectedMediaResource.MANIFEST, paused = false, position = 500, live = true)
            runCurrent()
            assertTrue(harness.state.value.canRetryPlaybackNotFound)
            coEvery { harness.repo.renewRejectedSource(harness.request) } coAnswers {
                started.complete(Unit)
                try { awaitCancellation() } finally { closed.complete(Unit) }
            }
            repeat(5) { harness.controller.retryPlaybackNotFound() }
            runCurrent()
            assertTrue(started.isCompleted)
            assertTrue(harness.state.value.isRenewingPlaybackSource)
            repeat(5) { harness.controller.retryPlaybackNotFound() }
            harness.controller.cancelPlaybackSourceRenewal()
            runCurrent()
            assertTrue(closed.isCompleted)
            assertFalse(harness.state.value.isRenewingPlaybackSource)
            assertTrue(harness.switches.isEmpty())
            coVerify(exactly = 2) { harness.repo.renewRejectedSource(harness.request) }
        }
    }

    @Test fun `segment and key 404 reports never launch a source search`() = runTest {
        withMocks {
            val harness = Harness(this)
            for (resource in listOf(RejectedMediaResource.SEGMENT, RejectedMediaResource.KEY, RejectedMediaResource.UNKNOWN)) {
                harness.controller.handlePlaybackNotFound(resource, paused = false, position = 1_001L, live = true)
                runCurrent()
                assertTrue(harness.state.value.canRetryPlaybackNotFound)
            }
            coVerify(exactly = 0) { harness.repo.renewRejectedSource(any()) }
        }
    }

    @Test fun `an exhausted renewal budget invalidates the rejected URL without a network lookup`() = runTest {
        withMocks {
            val harness = Harness(this)
            coEvery { harness.repo.invalidateRejectedSource(harness.request) } returns Unit
            assertTrue(harness.controller.sourceRenewalBudget.reserve(manual = false, now = 0L))
            harness.controller.handlePlaybackNotFound(RejectedMediaResource.ENTRY, paused = true, position = 1_000L, live = false)
            runCurrent()
            assertTrue(harness.state.value.canRetryPlaybackNotFound)
            coVerify(exactly = 1) { harness.repo.invalidateRejectedSource(harness.request) }
            coVerify(exactly = 0) { harness.repo.renewRejectedSource(any()) }
        }
    }

    private inline fun withMocks(block: () -> Unit) {
        val targets = arrayOf(
            "com.nuvio.tv.ui.screens.player.PlayerRuntimeControllerStreamsKt",
            "com.nuvio.tv.ui.screens.player.PlayerLoadingDiagnosticsKt",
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
        private var pending: PlaybackNotFound? = null
        private var running: Job? = null
        val controller = mockk<PlayerRuntimeController>(relaxed = true)

        init {
            val consent = PlaybackHttpConsent().apply { beginAttempt() }
            val policy = MutableStateFlow(PlaybackHttpModeState(policy = PlaybackHttpPolicy(PlaybackHttpMode.ALLOW), reading = false))
            val preference = mockk<PlaybackHttpModePreference> { every { this@mockk.state } returns policy }
            val local = mockk<DeviceLocalPlayerPreferences> { every { playbackHttpMode } returns preference }
            val resolver = mockk<DirectDebridResolver>()
            coEvery { resolver.resolveToPlayableStream(next, 2, 3, forceRefresh = true) } returns DirectDebridPlayableResult.Success(next)
            every { controller.context } returns mockk<Context>(relaxed = true)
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
            every { controller.sourceRenewalJob } answers { running }
            every { controller.sourceRenewalJob = any() } answers { running = firstArg() }
            every { controller.playbackNotFound } answers { pending }
            every { controller.playbackNotFound = any() } answers { pending = firstArg() }
            every { controller.currentSourceStreamsRequest() } returns SourceStreamsRequest("series", "episode-3", 2, 3)
            every { controller.recordLoadingDiagnosticEvent(any(), any(), any(), any()) } returns Unit
            every { controller.switchToSourceStream(any(), any()) } answers { switches += firstArg<Stream>() to secondArg<RenewalResume?>() }
        }
    }
}
