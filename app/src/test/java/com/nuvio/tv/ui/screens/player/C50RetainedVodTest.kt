package com.nuvio.tv.ui.screens.player

import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.ui.screens.player.PlaybackSourceRenewalControllerTest.Harness
import io.mockk.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class C50RetainedVodTest {
    private val episode = VodSample(600_000, 612_000, 12_000, 1_440_000, 0, 0, 1024, 10, 20)

    @Test fun requireRealPlayoutHeadroomAndIndependentOutputs() {
        assertTrue(episode.hasUsableReserve(3000, 1f, null))
        assertTrue(episode.copy(readEdge = -1).hasUsableReserve(3000, 1f, 300))
        assertFalse(episode.hasUsableReserve(12000, 1f, 300))
        assertFalse(episode.hasUsableReserve(6000, 2f, 300))
        for (sample in listOf(
            episode.copy(buffered = 600_001, total = 1), episode.copy(buffered = 604_999, total = 4999),
            episode.copy(duration = C.TIME_UNSET), episode.copy(position = -1), episode.copy(total = 0),
            episode.copy(duration = 615_000), episode.copy(buffered = 1_500_000, total = 900_000),
            episode.copy(video = null), episode.copy(audio = null), episode.copy(video = 0),
            episode.copy(audio = 0), episode.copy(readEdge = -1)
        )) assertFalse(sample.toString(), sample.hasUsableReserve(3000, 1f, null))
    }

    @Test fun requireContinuousSamplingAndRestartIntervalForAnyChange() {
        val s = RetainedVodSample(episode, 100, 10, 20, 0, 1, 2, 3, 1f, mockk<Network>())
        for (next in listOf(null, s.copy(received = 101), s.copy(audioTrack = 2),
            s.copy(subtitleTrack = 3), s.copy(assIdentity = 44), s.copy(addonTrack = 35), s.copy(sidecarGeneration = 4), s.copy(speed = 1.2f),
            s.copy(videoQueued = 11), s.copy(audioQueued = 21), s.copy(dropped = 1),
            s.copy(media = episode.copy(video = 11)), s.copy(media = episode.copy(audio = 21)),
            s.copy(media = episode.copy(position = 600_001)), s.copy(media = episode.copy(readEdge = 1025))
        )) {
            val probe = RetainedVodProbe()
            for (second in 0..14) assertFalse(probe.observe(second * 1000L, s))
            assertFalse(probe.observe(15000, next))
            for (second in 16..30) assertFalse(probe.observe(second * 1000L, s))
            assertTrue(probe.observe(31000, s))
            assertFalse(probe.observe(36000, s))
        }
    }

    @Test fun urlRotationAndRenewalDoNotRestoreBudget() {
        val session = PlaybackRecoverySession()
        assertTrue(session.reserveRetainedVod())
        session.useUrl("https://example.invalid/new")
        assertFalse(session.reserveRetainedVod())
        session.reset()
        assertTrue(session.reserveRetainedVod())
    }

    private class Run(val h: Harness) {
        val c = h.controller
        val p = mockk<ExoPlayer>(relaxed = true)
        val net = PlaybackNetworkRecoveryTest.Fixture()
        val video = DecoderCounters().apply { renderedOutputBufferCount = 8 }
        val audio = DecoderCounters().apply { renderedOutputBufferCount = 9 }
        var loading = false
        var bytes = 100L

        init {
            var watch: Job? = null
            var choice: RecoveryIntent? = null
            every { c._exoPlayer } returns p
            every { c.stallWatchdogJob } answers { watch }
            every { c.stallWatchdogJob = any() } answers { watch = firstArg() }
            every { c.vodChoiceIntent } answers { choice }
            every { c.vodChoiceIntent = any() } answers { choice = firstArg() }
            every { c.lastExoSeekAtMs } returns null
            every { c.pendingPreviewSeekPosition } returns null
            every { c.pendingResumeProgress } returns null
            every { c.externalAss } returns null
            every { c.pendingAudioSelectionAfterSubtitleRefresh } returns null
            every { c.hasRenderedFirstFrame } returns true
            every { c.currentPlayerSettingsForReport } returns PlayerSettings()
            every { c.usageVisit?.receivedBytes() } answers { bytes }
            every { p.playbackState } returns Player.STATE_BUFFERING
            every { p.isCurrentMediaItemSeekable } returns true
            every { p.currentPosition } returns 600_000L
            every { p.bufferedPosition } returns 612_000L
            every { p.totalBufferedDuration } returns 12_000L
            every { p.duration } returns 1_440_000L
            every { p.playWhenReady } returns true
            every { p.playerError } returns null
            every { p.videoDecoderCounters } returns video
            every { p.audioDecoderCounters } returns audio
            every { p.playbackParameters } returns PlaybackParameters.DEFAULT
            every { p.isLoading } answers { loading }
            val policy = checkNotNull(c.deviceLocalPlayerPreferences.playbackHttpMode.state.value.policy)
            val attempt = PlaybackHttpAttempt(1L, policy, null)
            every { c.exoHttpAttempt } returns attempt
            val consent = mockk<PlaybackHttpConsent>(relaxed = true)
            every { consent.isCurrent(attempt) } returns true
            every { c.playbackHttpConsent } returns consent
            net.validated = true
            net.active = net.wifi
            c.playbackRecoverySession.playbackNetwork = net.wifi
            every { h.context.getSystemService(ConnectivityManager::class.java) } returns net.manager
        }
    }

    private fun exercise(block: TestScope.(Run) -> Unit) = runTest {
        mockkStatic(SystemClock::class)
        try {
            every { SystemClock.elapsedRealtime() } answers { testScheduler.currentTime }
            PlaybackSourceRenewalControllerTest().withMocks {
                val r = Run(Harness(this))
                try {
                    r.c.maybeScheduleStallWatchdog()
                    block(r)
                    verify(exactly = 0) { r.p.seekTo(any<Long>()) }
                    assertTrue(r.h.switches.isEmpty())
                } finally {
                    r.c.cancelPlaybackSourceRenewal()
                    r.c.cancelStallWatchdog()
                }
            }
        } finally {
            unmockkStatic(SystemClock::class)
        }
    }

    private fun TestScope.tick(ms: Long) { advanceTimeBy(ms); runCurrent() }

    @Test fun singlePrepareAtPlayheadThenOfferInsteadOfAutomaticRetryChain() = exercise { r ->
        tick(17_999)
        verify(exactly = 0) { r.p.stop() }
        assertEquals(600_000L, r.c.playbackRecovery?.resumePosition)
        tick(1)
        assertTrue(r.c.playbackRecoverySession.retainedVodUsed)
        assertEquals(1, r.c.playbackRecovery?.attempts)
        tick(90_000)
        assertNull(r.c.playbackRecovery)
        assertEquals(PlaybackWait.CHOICE, r.h.state.value.playbackWait)
        verify(exactly = 1) { r.p.stop() }
        verify(exactly = 1) { r.p.prepare() }
    }

    @Test fun lastMomentRefillLoadingAndNetworkChangeCancelTheReopen() {
        val changes = listOf<(Run) -> Unit>(
            { it.bytes++ }, { it.video.queuedInputBufferCount++ }, { it.audio.renderedOutputBufferCount++ },
            { it.net.active = null }, { it.loading = true }, { it.c.newPlaybackCommand(seek = 44_000L) },
            { it.c.playbackRecoverySession.deferForServer(17_000, 50_000) }
        )
        for (change in changes) exercise { r ->
            tick(17_000)
            assertNotNull(r.c.playbackRecovery)
            change(r)
            tick(4000)
            verify(exactly = 0) { r.p.stop() }
            verify(exactly = 0) { r.p.prepare() }
        }
    }

    @Test fun staticChannelOrLatchedLiveSourceCannotTriggerRetainedVodRecovery() {
        for (latch in listOf(false, true)) exercise { r ->
            every { r.c.contentType } returns if (latch) "movie" else "channel"
            every { r.c.livePlaybackLatched } returns latch
            tick(24_000)
            assertFalse(r.c.playbackRecoverySession.retainedVodUsed)
            verify(exactly = 0) { r.p.stop() }
        }
    }

    @Test fun loadingAndTunneledPlaybackStayUnderConservativeSupervision() = exercise { r ->
        r.loading = true
        tick(23_000)
        every { r.p.isTunnelingEnabled } returns true
        r.loading = false
        tick(24_000)
        assertEquals(PlaybackWait.CHOICE, r.h.state.value.playbackWait)
        assertFalse(r.c.playbackRecoverySession.retainedVodUsed)
        verify(exactly = 0) { r.p.stop() }
    }
}
