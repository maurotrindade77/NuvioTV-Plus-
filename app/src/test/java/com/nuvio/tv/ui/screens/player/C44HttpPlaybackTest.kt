package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.nuvio.tv.core.party.PartyUiState
import com.nuvio.tv.data.local.InternalPlayerEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import com.nuvio.tv.core.network.MediaConnectionPhase
import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import com.nuvio.tv.core.network.sourceRetryAfterMs
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress

class C44HttpPlaybackTest {
    private var now = 0L
    private val history = PlaybackAttemptHistory { now }
    private val record = history.open(1, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
    private val ask = "bytes=160-191"
    private val answer = "bytes 160-191/4096"
    private fun seek() = checkNotNull(record.requestSeek(SeekOrigin.STEP, 152_288, 142_138, SeekSync.PREVIOUS, false))
    private fun summary() = checkNotNull(record.snapshot(now).summary)

    @Test fun failedRangeRearmsHeadersWithoutInferringAnUnknownCommand() {
        val command = seek()
        record.range(206, ask, answer)
        record.range(502, ask, null)
        record.range(302, ask, null)
        record.range(206, ask, answer)
        record.range(206, ask, answer)
        record.checkedRange(null, 206, ask, answer, null)
        val headers = record.snapshot(now).events.filter { it.metrics?.contains("headers") == true }
        assertEquals(listOf(206L, 502L, 206L), headers.map { it.value })
        assertTrue(headers.all { it.metrics!!.startsWith("cmd=? ") })
        assertNull(summary().seeks.single().recoveredRange)
        record.range(206, ask, answer, command)
        assertTrue(record.snapshot(now).events.last().metrics!!.startsWith("cmd=1 headers"))
    }

    @Test fun firstCheckedResponseAfterFailureSurvivesEvictionWithoutInventingProgress() {
        val command = seek()
        now = 436
        record.network(MediaConnectionPhase.HEADERS, 502)
        record.range(502, ask, null, command)
        now += 100
        record.network(MediaConnectionPhase.HEADERS, 206)
        record.range(206, ask, answer, command)
        assertNull(summary().seeks.single().recoveredRange)
        record.checkedRange(command, 206, ask, answer, null)
        now++
        record.checkedRange(command, 206, "bytes=192-", "bytes 192-223/4096", null)
        repeat(120) { record.event(AttemptEvent.LOADING) }
        val saved = summary()
        val seek = saved.seeks.single()
        val recovered = checkNotNull(seek.recoveredRange)
        assertEquals(536L, recovered.atMs)
        assertEquals(206L, recovered.value)
        assertEquals("cmd=1 checked=partial Range=160-191 Content-Range=160-191", recovered.metrics)
        assertEquals(2, saved.responses)
        assertNull(saved.firstByte)
        assertNull(seek.outcome)
        assertEquals(40, record.snapshot(now).events.size)
        record.firstBodyByte()
        assertEquals(537L, summary().firstByte)
        assertNull(summary().seeks.single().outcome)
    }

    @Test fun supersededCommandAndAnotherPreparationCannotConsumeTheNewInterval() {
        val stale = seek()
        record.range(502, ask, null, stale)
        val current = seek()
        val other = history.open(2, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
        repeat(2) { other.requestSeek(SeekOrigin.PREVIEW, 30, 20, SeekSync.CLOSEST, true) }
        val before = record.snapshot(now)
        for (token in listOf(stale, checkNotNull(other.captureCommand()))) {
            record.range(206, ask, answer, token)
            record.checkedRange(token, 206, ask, answer, null)
            record.checkedRange(token, 206, ask, answer, IntervalIssue.SIZE)
            record.seekResult(180_255, SeekOutcome.ADVANCED, token)
        }
        assertEquals(before, record.snapshot(now))
        record.range(502, ask, null, current)
        record.checkedRange(current, 206, ask, answer, null)
        record.seekResult(142_000, SeekOutcome.PAUSED_READY, current)
        assertNull(summary().seeks.first().outcome)
        assertEquals(142_000L, summary().seeks.last().position)
        assertNotNull(summary().seeks.last().recoveredRange)
    }

    @Test fun rejectedResponsesAndOverflowCannotBecomeValidatedEvidence() {
        val command = seek()
        record.range(502, "bytes=1-9223372036854775808", "private", command)
        record.range(502, "bytes=1-2 token=private", null, command)
        assertEquals(2, record.snapshot(now).events.size)
        for (issue in IntervalIssue.entries) {
            record.range(206, ask, "private", command)
            record.checkedRange(command, 206, ask, "private", issue)
            assertNull(summary().seeks.single().recoveredRange)
        }
        record.checkedRange(command, 200, ask, null, null)
        val result = checkNotNull(summary().seeks.single().recoveredRange)
        assertEquals(200L, result.value)
        assertTrue(result.metrics!!.contains("checked=full"))
        assertFalse(record.snapshot(now).toString().contains("private"))
    }

    @Test fun closeClearExpiryAndProfileSwitchDoNotResurrectLateEvidence() {
        val command = seek()
        record.range(502, ask, null, command)
        record.close()
        val before = record.snapshot(now)
        record.checkedRange(command, 206, ask, answer, null)
        record.seekResult(180_255, SeekOutcome.READY, command)
        assertEquals(before, record.snapshot(now))
        assertNull(record.captureCommand())
        val second = history.open(2, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
        val other = second.captureCommand()
        history.clear(2)
        second.range(502, ask, null, other)
        second.checkedRange(other, 206, ask, answer, null)
        assertTrue(history.read(2).isEmpty())
        now = PlaybackAttemptHistory.TTL_MS - 1
        assertEquals(before, history.read(1).single())
        now++
        assertTrue(history.read(1).isEmpty())
    }

    @Test fun realInterceptorRejectsWrongBytesThenValidatesRedirectWithoutExtraRequests() {
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val url = server.url("/video.mp4?token=private")
            val command = seek()
            val access = MediaHttpAccess(MediaHttpPermit(), connectionTrace = { record })
            val client = OkHttpClient.Builder().eventListenerFactory(PlaybackConnectionEvents.scopedTo(access))
                .addInterceptor(ProgressiveRangeCheck(url) { command }).build()
            val request = Request.Builder().url(url).header("Range", ask).build()
            fun partial(interval: String) = MockResponse().setResponseCode(206).setBody("x".repeat(32))
                .setHeader("Content-Type", "video/mp4").setHeader("Content-Range", interval)
            server.enqueue(MockResponse().setResponseCode(502))
            server.enqueue(partial("bytes 0-31/4096"))
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/redirect.mp4"))
            server.enqueue(partial(answer))
            client.newCall(request).execute().use { assertEquals(502, it.code) }
            val failure = runCatching { client.newCall(request).execute().use { it.body.bytes() } }.exceptionOrNull()
            assertEquals(IntervalIssue.RANGE, (failure as MediaIntervalFailure).reason)
            assertNull(summary().seeks.single().recoveredRange)
            client.newCall(request).execute().use { assertEquals(32, it.body.bytes().size) }
            assertEquals(206L, summary().seeks.single().recoveredRange?.value)
            assertEquals(listOf(502, 206, 302, 206), summary().recentStatuses)
            assertEquals(4, summary().responses)
            assertEquals(4, server.requestCount)
            val canceled = client.newCall(request)
            canceled.cancel()
            val before = record.snapshot(now)
            assertTrue(runCatching { canceled.execute().close() }.isFailure)
            assertEquals(before, record.snapshot(now))
            assertFalse(before.toString().contains("private"))
            assertEquals(4, server.requestCount)
        }
    }

    @Test fun serverWaitAndSameSourceCadenceDoNotCreateExtraLookups() {
        for (code in listOf(429, 502, 503)) {
            val failure = PlaybackRecoveryFailure("fixture", RejectedMediaResource.MANIFEST, code,
                renew = false, renewBeforeReopening = false, canReopen = true)
            val incident = PlaybackRecoveryIncident(PlaybackHttpPolicy(PlaybackHttpMode.ALLOW),
                RenewalResume(null, false), "https://fixture.invalid/index.m3u8", failure)
            assertEquals(2_000L, incident.delayMs(15_000))
            assertEquals(1, incident.nextAttempt())
            assertEquals(5_000L, incident.delayMs(32_000))
            assertEquals(2, incident.nextAttempt())
            assertEquals(15_000L, incident.delayMs(52_000))
            incident.deferForServer(52_000, sourceRetryAfterMs("30"))
            assertEquals(30_000L, incident.delayMs(52_000))
            assertFalse(incident.reserveLookup(81_999))
            assertTrue(incident.reserveLookup(82_000))
            assertFalse(incident.reserveLookup(141_999))
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun entry502PreservesTheRewindAndRechecksItBeforePreparingTheSamePlayer() = runTest {
        PlaybackSourceRenewalControllerTest().withMocks {
            for (stillRejected in listOf(true, false)) {
                val harness = PlaybackSourceRenewalControllerTest.Harness(this)
                val controller = harness.controller
                val player = mockk<ExoPlayer>(relaxed = true)
                val observation = VodSeekObservation { testScheduler.currentTime }
                val error = mockk<PlaybackException> { every { cause } returns null }
                val http = InvalidResponseCodeException(502, "fixture", null, emptyMap(),
                    DataSpec(mockk<android.net.Uri>()), byteArrayOf())
                var raw = 180_255L
                every { controller._exoPlayer } returns player
                every { controller.vodSeek } returns observation
                every { player.duration } returns 900_000L
                every { player.currentPosition } answers { raw }
                every { player.isCurrentMediaItemSeekable } returns true
                every { player.seekParameters } returns SeekParameters.EXACT
                observation.request(player, 152_288, true, 142_138, SeekSync.PREVIOUS)
                advanceTimeBy(3_227)
                assertTrue(controller.handleNetworkPlaybackFailure(error, "502", raw, false,
                    false, http, RejectedMediaResource.ENTRY))
                assertEquals(142_138L, controller.playbackRecovery?.resumePosition)
                assertEquals(152_288L, observation.confirmed(player, raw))
                advanceTimeBy(1_999)
                verify(exactly = 0) { player.prepare() }
                if (!stillRejected) raw = 142_000L
                advanceTimeBy(1)
                runCurrent()
                verify(exactly = 1) { player.prepare() }
                if (stillRejected) {
                    verifyOrder {
                        player.setSeekParameters(SeekParameters.PREVIOUS_SYNC)
                        player.seekTo(142_138L)
                        player.setSeekParameters(SeekParameters.EXACT)
                        player.prepare()
                    }
                } else verify(exactly = 0) { player.seekTo(any<Long>()) }
                controller.cancelPlaybackSourceRenewal()
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun jitterAfterRetryAfterRestoresRewindOnlyAtDeadline() = runTest {
        mockkStatic(SystemClock::class)
        try {
            every { SystemClock.elapsedRealtime() } answers { testScheduler.currentTime }
            PlaybackSourceRenewalControllerTest().withMocks {
                val h = PlaybackSourceRenewalControllerTest.Harness(this)
                val c = h.controller
                val p = mockk<ExoPlayer>(relaxed = true)
                val observation = VodSeekObservation { testScheduler.currentTime }
                var raw = 180_255L
                every { c._exoPlayer } returns p
                every { c.vodSeek } returns observation
                every { p.duration } returns 900_000L
                every { p.currentPosition } answers { raw }
                every { p.isCurrentMediaItemSeekable } returns true
                every { p.seekParameters } returns SeekParameters.EXACT
                observation.request(p, 152_288, true, 142_138, SeekSync.PREVIOUS)
                advanceTimeBy(3_227)
                entryFailure(c, raw, "30")
                raw++
                advanceTimeBy(29_999)
                runCurrent()
                verify(exactly = 0) { p.seekTo(any<Long>()) }
                verify(exactly = 0) { p.prepare() }
                advanceTimeBy(1)
                runCurrent()
                verifyOrder {
                    p.setSeekParameters(SeekParameters.PREVIOUS_SYNC)
                    p.seekTo(142_138L)
                    p.setSeekParameters(SeekParameters.EXACT)
                    p.prepare()
                }
                entryFailure(c, raw)
                assertEquals(142_138L, c.playbackRecovery?.resumePosition)
                c.cancelPlaybackSourceRenewal()
            }
        } finally {
            unmockkStatic(SystemClock::class)
        }
    }

    private fun entryFailure(c: PlayerRuntimeController, position: Long, delay: String? = null) {
        val error = mockk<PlaybackException> { every { cause } returns null }
        val headers = delay?.let { mapOf("Retry-After" to listOf(it)) }.orEmpty()
        val response = InvalidResponseCodeException(502, "fixture", null, headers,
            DataSpec(mockk<android.net.Uri>()), byteArrayOf())
        assertTrue(c.handleNetworkPlaybackFailure(error, "502", position, false, false,
            response, RejectedMediaResource.ENTRY))
    }

    private fun afterRebuild(h: PlaybackSourceRenewalControllerTest.Harness): PlaybackRecoveryIncident {
        val c = h.controller
        val p = mockk<ExoPlayer>(relaxed = true)
        every { p.duration } returns 900_000L
        every { c._exoPlayer } returns p
        every { c.vodSeek } returns VodSeekObservation()
        val policy = checkNotNull(c.deviceLocalPlayerPreferences.playbackHttpMode.state.value.policy)
        val failure = PlaybackRecoveryFailure("502", RejectedMediaResource.ENTRY, 502, false, false, true)
        val incident = PlaybackRecoveryIncident(policy, RenewalResume(142_138, false),
            c.currentStreamUrl, failure, c.playbackRecoverySession)
        c.playbackRecovery = incident
        repeat(2) { incident.nextAttempt() }
        incident.preparing = true
        h.state.value = h.state.value.copy(pendingSeekPosition = 142_138)
        incident.pendingVodRebuild = PendingVodRebuild(c, 142_138)
        return incident
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun repeatedZeroBeforeReadyKeepsThePendingTargetAndExtendsServerWait() = runTest {
        mockkStatic(SystemClock::class)
        try {
            every { SystemClock.elapsedRealtime() } answers { testScheduler.currentTime }
            PlaybackSourceRenewalControllerTest().withMocks {
                val h = PlaybackSourceRenewalControllerTest.Harness(this)
                val c = h.controller
                val incident = afterRebuild(h)
                entryFailure(c, 0)
                assertFalse(incident.preparing)
                assertEquals(142_138L, incident.resumePosition)
                val job = c.sourceRenewalJob
                advanceTimeBy(1_000)
                entryFailure(c, 0, "30")
                entryFailure(c, 0)
                assertSame(job, c.sourceRenewalJob)
                assertEquals(30_000L, incident.serverWaitMs(testScheduler.currentTime))
                advanceTimeBy(29_999)
                runCurrent()
                assertEquals(1L, incident.serverWaitMs(testScheduler.currentTime))
                assertEquals(142_138L, incident.resumePosition)
                assertEquals(2, incident.attempts)
                c.cancelPlaybackSourceRenewal()
            }
        } finally {
            unmockkStatic(SystemClock::class)
        }
    }

    @Test fun pendingRebuildCannotCrossAnIdentityChangeOrOverrideARealZero() = runTest {
        PlaybackSourceRenewalControllerTest().withMocks {
            for (change in listOf("command", "profile", "owner", "episode", "video", "source",
                "generation", "player", "unknownPlayer", "cleared", "zero", "ready")) {
                val h = PlaybackSourceRenewalControllerTest.Harness(this)
                val c = h.controller
                val incident = afterRebuild(h)
                entryFailure(c, 0)
                assertEquals(142_138L, incident.resumePosition)
                when (change) {
                    "command" -> c.commandSerial++
                    "profile" -> every { c.profileId } returns 2
                    "owner" -> every { c.playerSettingsDataStore.currentUsageOwner(any()) } returns false
                    "episode" -> every { c.currentEpisode } returns 99
                    "video" -> every { c.currentVideoId } returns "next"
                    "source" -> every { c.currentStreamUrl } returns "https://fixtures.invalid/other"
                    "generation" -> c.playbackHttpConsent.beginAttempt()
                    "player", "unknownPlayer" -> {
                        val replacement = mockk<ExoPlayer>(relaxed = true)
                        every { replacement.duration } returns if (change == "player") 900_000L else 0L
                        every { c._exoPlayer } returns replacement
                    }
                    "cleared" -> h.state.value = h.state.value.copy(pendingSeekPosition = null)
                    "zero" -> c.newPlaybackCommand(seek = 0L)
                    "ready" -> c.onPlaybackRecoveryReady()
                }
                entryFailure(c, 0)
                // With neither a known duration nor continuity, zero has no usable time.
                if (change == "unknownPlayer") assertNull(change, incident.resumePosition)
                else assertEquals(change, 0L, incident.resumePosition)
                assertNull(change, incident.pendingVodRebuild)
                c.cancelPlaybackSourceRenewal()
            }
        }
    }

    // Exercise the real event handler and retry jobs. Record the position at
    // reinitialization: pendingSeekPosition alone survives a canceled job.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun TestScope.withReopening(
        verifyReopen: (PlaybackSourceRenewalControllerTest.Harness, PlaybackRecoveryIncident, List<Long?>) -> Unit,
    ) {
        val hooks = arrayOf("PlayerRuntimeControllerLifecycleKt", "PlayerRuntimeControllerInitializationKt")
            .map { "com.nuvio.tv.ui.screens.player.$it" }.toTypedArray()
        mockkStatic(SystemClock::class)
        mockkStatic(*hooks)
        try {
            every { SystemClock.elapsedRealtime() } answers { testScheduler.currentTime }
            PlaybackSourceRenewalControllerTest().withMocks {
                val h = PlaybackSourceRenewalControllerTest.Harness(this)
                val c = h.controller
                val opened = mutableListOf<Long?>()
                var manual = false
                fun player() = mockk<ExoPlayer>(relaxed = true) {
                    every { duration } returns 900_000L
                    every { playWhenReady } returns true
                    every { playbackState } returns Player.STATE_BUFFERING
                }
                var active: ExoPlayer? = player()
                every { c._exoPlayer } answers { active }
                every { c.vodSeek } returns VodSeekObservation { testScheduler.currentTime }
                every { c.userPausedManually } answers { manual }
                every { c.userPausedManually = any() } answers { manual = firstArg() }
                every { c.party.state } returns MutableStateFlow(PartyUiState())
                every { c.currentInternalPlayerEngine } returns InternalPlayerEngine.EXOPLAYER
                every { c.exoHttpAttempt } returns null
                every { c.liveWindowRecovery } returns null
                every { c.releasePlayer(false, false, true) } answers {
                    active = null
                    c.vodSeek.clear()
                    c.playbackHttpConsent.beginAttempt()
                    Unit
                }
                every { c.reinitializeCurrentStream(false, true) } answers {
                    opened.add(h.state.value.pendingSeekPosition)
                    active = player()
                }
                try {
                    entryFailure(c, 142_138)
                    advanceTimeBy(2_000)
                    runCurrent()
                    entryFailure(c, 142_138)
                    advanceTimeBy(5_000)
                    runCurrent()
                    assertEquals(listOf(142_138L), opened)
                    verifyReopen(h, checkNotNull(c.playbackRecovery), opened)
                } finally {
                    c.cancelPlaybackSourceRenewal()
                }
            }
        } finally {
            unmockkStatic(*hooks)
            unmockkStatic(SystemClock::class)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun playAfterPausePreservesOnlyTheOutstandingRewindAndServerDeadline() = runTest {
        for (duplicate in listOf(false, true)) withReopening { h, incident, opened ->
            val c = h.controller
            entryFailure(c, 0, "30")
            advanceTimeBy(1_000)
            c.onEvent(PlayerEvent.OnPlayPause, false)
            assertTrue(c.userPausedManually)
            advanceTimeBy(750)
            c.onEvent(PlayerEvent.OnPlayPause, false)
            assertFalse(c.userPausedManually)
            if (duplicate) entryFailure(c, 0)
            assertEquals(28_250L, incident.serverWaitMs(testScheduler.currentTime))
            advanceTimeBy(28_249)
            runCurrent()
            assertEquals(2, incident.attempts)
            assertEquals(1, opened.size)
            advanceTimeBy(1)
            runCurrent()
            assertEquals(3, incident.attempts)
            assertEquals(listOf(142_138L, 142_138L), opened)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun timeoutReopensWithoutAnErrorUnlessTheSeekWasConsumedOrReplaced() = runTest {
        for (action in listOf("timeout", "ready", "consumed", "profile", "detachedChange", "exit")) {
            withReopening { h, incident, opened ->
                val c = h.controller
                advanceTimeBy(29_999)
                runCurrent()
                assertNotNull(c._exoPlayer)
                when (action) {
                    "ready" -> c.onPlaybackRecoveryReady()
                    "consumed" -> h.state.value = h.state.value.copy(pendingSeekPosition = null)
                    "profile" -> every { c.profileId } returns 2
                }
                advanceTimeBy(1)
                runCurrent()
                if (action == "detachedChange") c.playbackHttpConsent.beginAttempt()
                if (action == "exit") c.cancelPlaybackSourceRenewal()
                if (action == "timeout") assertNull(c._exoPlayer)
                else if (action in listOf("ready", "consumed", "profile")) assertNotNull(c._exoPlayer)
                advanceTimeBy(14_999)
                runCurrent()
                assertEquals(1, opened.size)
                advanceTimeBy(1)
                runCurrent()
                assertEquals(action, if (action == "timeout") 3 else 2, incident.attempts)
                assertEquals(action, if (action == "timeout") 2 else 1, opened.size)
                assertEquals(142_138L, opened.last())
            }
        }
    }

    @Test fun playDoesNotAdoptASeekOrAChangedPlayerDuringPause() = runTest {
        for (change in listOf("zero", "generation", "player", "session", "command", "owner", "source")) {
            withReopening { h, incident, _ ->
                val c = h.controller
                entryFailure(c, 0, "30")
                c.onEvent(PlayerEvent.OnSetPaused(true), false)
                assertTrue(c.userPausedManually)
                when (change) {
                    "zero" -> c.newPlaybackCommand(seek = 0L)
                    "generation" -> c.playbackHttpConsent.beginAttempt()
                    "player" -> {
                        val other = mockk<ExoPlayer>(relaxed = true)
                        every { other.duration } returns 900_000L
                        every { c._exoPlayer } returns other
                    }
                    "session" -> every { c.playbackRecoverySession } returns PlaybackRecoverySession()
                    "command" -> c.commandSerial++
                    "owner" -> every { c.playerSettingsDataStore.currentUsageOwner(any()) } returns false
                    "source" -> every { c.currentStreamUrl } returns "https://fixtures.invalid/changed"
                }
                c.onEvent(PlayerEvent.OnSetPaused(false), false)
                entryFailure(c, 0)
                assertEquals(change, 0L, incident.resumePosition)
                assertNull(change, incident.pendingVodRebuild)
            }
        }
    }
}
