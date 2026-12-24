package com.nuvio.tv.ui.screens.player

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsManifest
import com.nuvio.tv.data.local.LogFact
import com.nuvio.tv.data.local.LogSample
import com.nuvio.tv.data.local.PlaybackContext
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.repository.AddonSourceRenewal
import io.mockk.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import java.net.UnknownHostException
import javax.net.ssl.SSLException

@OptIn(ExperimentalCoroutinesApi::class)
class C35PlaybackTest {
    private val source = Stream("Channel", null, "01", "https://example.org/new", null, null, null,
        null, null, "Addon", null, addonSourceKey = "installed")
    private val alternate = source.copy(description = "03", url = "https://example.org/b")
    private val original = CachedSourceIdentity("Addon", "Channel", null, null, null,
        addonKey = "installed", description = "01")
    private val old = "https://example.org/old"
    private val reply = AddonSourceRenewal(listOf(source, alternate), 200, networkResponse = true)

    @Test fun stableProgressDoesNotChargeTheNext517SecondsToTransition() {
        val a = AttemptAccumulator()
        a.add(AttemptTimelineEvent(2422, AttemptEvent.PLAYING))
        a.add(AttemptTimelineEvent(7410, AttemptEvent.RECOVERY, recovery = TraceRecoveryAction.STABLE_PROGRESS))
        a.add(AttemptTimelineEvent(524576, AttemptEvent.SESSION_EXIT))
        val summary = a.snapshot(524576, 3, 1)
        assertEquals(522154L, summary.clocks[AttemptPhase.PLAYING])
        assertEquals(0L, summary.clocks[AttemptPhase.TRANSITION] ?: 0L)
        assertEquals(1, summary.counts[AttemptEvent.RECOVERY])
        assertEquals(524576L, summary.clocks.values.sum())
    }

    @Test fun stableSignalDoesNotForceAPausedClockIntoPlaying() {
        val a = AttemptAccumulator()
        a.add(AttemptTimelineEvent(1500, AttemptEvent.PAUSE))
        a.add(AttemptTimelineEvent(2000, AttemptEvent.RECOVERY, recovery = TraceRecoveryAction.STABLE_PROGRESS))
        assertEquals(3500L, a.snapshot(5000, 2, 1).clocks[AttemptPhase.PAUSED])
    }

    @Test fun slidingWindowReplayFromP755SeparatesOutputFromClock() {
        // Time relative to the first warning, position, rendered video and audio.
        val rows = listOf(
            intArrayOf(-13048, 5342, 34660, 54224),
            intArrayOf(-12045, 6349, 34690, 54272),
            intArrayOf(-11041, 7354, 34720, 54320),
            intArrayOf(-10037, 8356, 34750, 54366),
            intArrayOf(-9033, 9361, 34780, 54413),
            intArrayOf(-8029, 10364, 34810, 54460),
            intArrayOf(-7026, 11369, 34840, 54508),
            intArrayOf(-6023, 12369, 34870, 54554),
            intArrayOf(-5021, 0, 34900, 54602),
            intArrayOf(-4016, 0, 34930, 54648),
            intArrayOf(-3011, 0, 34960, 54696),
            intArrayOf(-2007, 0, 34990, 54742),
            intArrayOf(-1004, 0, 35021, 54790),
            intArrayOf(0, 0, 35051, 54836),
            intArrayOf(1003, 0, 35081, 54884),
            intArrayOf(2011, 385, 35111, 54930),
            intArrayOf(3013, 1383, 35141, 54978),
            intArrayOf(4016, 2387, 35171, 55024),
            intArrayOf(5020, 3390, 35201, 55072),
            intArrayOf(6022, 0, 35231, 55118),
            intArrayOf(7027, 0, 35261, 55166),
            intArrayOf(8029, 0, 35291, 55212),
            intArrayOf(9032, 0, 35321, 55260),
            intArrayOf(10035, 0, 35352, 55307),
            intArrayOf(11039, 0, 35382, 55354),
            intArrayOf(12046, 402, 35411, 55400),
            intArrayOf(13048, 1405, 35442, 55448),
        )
        fun replay(live: Boolean): List<String> {
            val p = OutputProbe()
            return rows.mapNotNull { (t, pos, v, a) ->
                p.sample(13048L + t, pos.toLong(), true, v, a, true, live)
            }
        }
        assertEquals(listOf("CLOCK_5", "CLOCK_5"), replay(false))
        assertTrue(replay(true).isEmpty())
    }

    @Test fun liveFreezeStillEscalatesAndAudioAloneDoesNotProveVideo() {
        fun run(movingAudio: Boolean): List<String> {
            val probe = OutputProbe()
            return (0..14).mapNotNull { i ->
                probe.sample(1000L * i, (15L - i) * 1000, true, 200, if (movingAudio) i else 10, true, true)
            }
        }
        assertEquals(listOf("CLOCK_5", "CLOCK_12"), run(false))
        assertEquals(listOf("VIDEO_UNCERTAIN"), run(true))
    }

    @Test fun playlistAdvanceIsNotEvidenceOfPlayoutByItself() {
        val before = LogSample(100, 1, "PLAY", 12369, 27703, 34870, 54554, 0, 18)
        val next = before.copy(at = 1102, position = 0, sequence = 19)
        assertFalse(next.windowMovedWithOutput(before))
        assertTrue(next.copy(video = 34900).windowMovedWithOutput(before))
        assertFalse(next.copy(attempt = 2, video = 34900).windowMovedWithOutput(before))
    }

    @Test fun reserveDefersLookupAndAvoidsNearEmptyPreflight() {
        assertEquals(29207L, liveLookupDelay(38207))
        assertEquals(42804L, liveLookupDelay(51804))
        assertEquals(2000L, liveLookupDelay(6000))
        assertNull(liveLookupDelay(4999))
    }

    @Test fun alternateMustBeAnIdentifiableDirectFreshSibling() {
        assertEquals(alternate, liveAlternative(reply, original, old, source))
        for (item in listOf(reply.copy(networkResponse = false), reply.copy(networkResponse = null),
            reply.copy(httpStatus = 304), reply.copy(retryAfterMs = 10), reply.copy(retryable = true))) {
            assertNull(liveAlternative(item, original, old, source))
        }
        for (bad in listOf(alternate.copy(addonSourceKey = "other"), alternate.copy(url = old + "#a"),
            alternate.copy(url = source.url), alternate.copy(url = "http://example.org/new"),
            alternate.copy(url = "https://localhost/b"), alternate.copy(url = "https://user@example.org/b"),
            alternate.copy(infoHash = "torrent"), alternate.copy(debridResolved = true),
            alternate.copy(description = null), alternate.copy(externalUrl = old), source)) {
            assertNull(liveAlternative(reply.copy(streams = listOf(bad)), original, old, source))
        }
    }

    @Test fun tryOriginalOnceThenOneFallbackOnlyWithFreshEvidence() {
        for (match in listOf(source, null)) {
            val plan = LiveRecoveryPlan()
            assertNull(plan.select(0, null, match, alternate, true) { error("premature fallback") })
            assertNull(plan.select(1000, null, source, null, true) { true })
            assertEquals(alternate, plan.select(5000, null, null, null, true) { true })
            assertNull(plan.select(10000, null, null, alternate, true) { true })
        }
    }

    @Test fun expiryCancellationAndUrlHistoryVetoFallback() {
        for (i in 0..3) {
            val plan = LiveRecoveryPlan()
            assertNull(plan.select(0, null, null, alternate, true) { true })
            if (i == 0) plan.clearCandidate()
            assertNull(plan.select(if (i == 1) 30001 else 3000, null, null, null, i != 2) { i != 3 })
        }
    }

    @Test fun typedOpeningFailuresNeverIncludeExceptionText() {
        val dns = PlaybackTraceFailure.classify(UnknownHostException("private.invalid"))
        assertEquals(TraceCause.DNS, dns.cause)
        assertFalse(dns.describe().contains("private"))
        assertEquals(TraceCause.TLS, PlaybackTraceFailure.classify(SSLException("secret")).cause)
        for ((code, reason) in listOf(2002 to TraceCause.TIMEOUT, 3002 to TraceCause.MANIFEST_PARSE,
            3001 to TraceCause.MEDIA_PARSE, 4001 to TraceCause.DECODER, 5001 to TraceCause.AUDIO_OUTPUT)) {
            val result = PlaybackTraceFailure.classify(PlaybackException("secret", null, code))
            assertEquals(reason, result.cause)
            assertFalse(result.describe().contains("secret"))
        }
    }

    @Test fun preserveFailureAndRecoveryAcrossTwoFullWindowsWithinExistingLimits() {
        val log = PlaybackContext()
        for (i in 0..200) {
            val t = 1000L * i
            log.sample(LogSample(t, 1, "PLAY", t, 10, null, null, 0), true)
            if (i == 38) log.event(LogFact(t, 1, "LOAD cause=http bufferMs=38207"), true)
            if (i == 76) log.event(LogFact(t, 1, "PLAYER cause=http bufferMs=0"), true)
            if (i == 82) log.event(LogFact(t, 2, "AUTO STABLE_PROGRESS"), false)
            log.event(LogFact(t, 1, "ROUTINE"))
        }
        assertEquals(96, log.events().size)
        assertEquals(128, log.samples().size)
        for (t in listOf(38000L, 76000L, 82000L)) {
            assertTrue(log.events().any { it.at == t })
            assertTrue(log.samples().any { it.at == t })
        }
    }

    @Test fun preparedRepliesStillRespectServerWaitAndDoNotRefundTheLookup() {
        val session = PlaybackRecoverySession()
        val failure = PlaybackRecoveryFailure("test", RejectedMediaResource.MANIFEST, 404, true, true, true)
        val incident = PlaybackRecoveryIncident(
            com.nuvio.tv.data.local.PlaybackHttpPolicy(com.nuvio.tv.data.local.PlaybackHttpMode.ALLOW),
            RenewalResume(null, false), old, failure, session
        )
        incident.livePlaylist = true
        assertTrue(session.reserveLookup(1000))
        assertEquals(2000L, incident.delayMs(10000))
        incident.preparedEquivalent = true
        assertEquals(0L, incident.delayMs(10000))
        session.deferForServer(10000, 73000)
        assertEquals(72000L, incident.delayMs(11000))
        assertFalse(session.reserveLookup(61000))
        assertTrue(session.reserveLookup(83000))
    }

    @Test fun actualControllerUsesOneLookupAndDoesNotStopTheLiveReserve() = runTest {
        mockkStatic(SystemClock::class)
        try {
            every { SystemClock.elapsedRealtime() } answers { testScheduler.currentTime }
            PlaybackSourceRenewalControllerTest().withMocks {
                val h = PlaybackSourceRenewalControllerTest.Harness(this)
                val c = h.controller
                val p = mockk<ExoPlayer>(relaxed = true)
                val network = mockk<Network>()
                val manager = mockk<ConnectivityManager>()
                every { h.context.getSystemService(ConnectivityManager::class.java) } returns manager
                every { manager.activeNetwork } returns network
                every { manager.getNetworkCapabilities(network) } returns mockk<NetworkCapabilities> {
                    every { hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } returns true
                }
                every { c._exoPlayer } returns p
                every { c.hasRenderedFirstFrame } returns true
                every { p.currentManifest } returns mockk<HlsManifest>()
                every { p.isPlaying } returns true
                every { p.totalBufferedDuration } returns 9000L
                c.playbackRecoverySession.continuity.observeWindow(1L, true, true, true, 150000)
                val url = h.request.url
                val uri = mockk<android.net.Uri>()
                every { uri.toString() } returns url
                val error = InvalidResponseCodeException(404, "Fixture", null, emptyMap(),
                    DataSpec(uri), byteArrayOf())
                val next = h.next.copy(name = "03", url = "https://fixtures.invalid/channel-c")
                coEvery { h.repo.renewRejectedSource(h.request) } returns reply.copy(streams = listOf(h.next, next))
                // The second rejection on the TV was followed by EXIT after 19.5 s.
                c.onLivePlaylistRejected(error, url, 51804)
                advanceTimeBy(19500)
                c.cancelLiveLookup()
                advanceTimeBy(43000)
                coVerify(exactly = 0) { h.repo.renewRejectedSource(any()) }
                c.onLivePlaylistRejected(error, url, 38207)
                advanceTimeBy(29206)
                coVerify(exactly = 0) { h.repo.renewRejectedSource(any()) }
                advanceTimeBy(8968)
                runCurrent()
                coVerify(exactly = 1) { h.repo.renewRejectedSource(any()) }
                verify(exactly = 0) { p.stop() }
                assertTrue(h.switches.isEmpty())
                val failure = mockk<PlaybackException> { every { cause } returns null }
                assertTrue(c.handleNetworkPlaybackFailure(failure, "test", 0, true, false, error,
                    RejectedMediaResource.MANIFEST))
                runCurrent()
                assertEquals(listOf(h.next), h.switches.map { it.first })
                assertTrue(h.fail(true, RejectedMediaResource.MANIFEST))
                advanceTimeBy(4999)
                assertEquals(1, h.switches.size)
                advanceTimeBy(1)
                runCurrent()
                assertEquals(listOf(h.next, next), h.switches.map { it.first })
                coVerify(exactly = 1) { h.repo.renewRejectedSource(any()) }
                c.cancelPlaybackSourceRenewal()
            }
        } finally {
            unmockkStatic(SystemClock::class)
        }
    }
}
