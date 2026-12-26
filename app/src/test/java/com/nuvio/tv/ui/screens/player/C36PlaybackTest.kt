package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.data.local.InternalPlayerEngine
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class C36PlaybackTest {

    @Test fun resumeBeforeAndAfterFirstFrameTimeout() = runTest {
        PlaybackSourceRenewalControllerTest().withMocks {
            val party = "com.nuvio.tv.ui.screens.player.PlayerRuntimeControllerPartyKt"
            mockkStatic(party)
            try {
                for (scenario in listOf("late", "early", "paused", "frame", "playKey",
                    "suppressed", "live", "buffering", "background", "preview", "movie", "ad", "stale")) {
                    exercise(scenario)
                }
            } finally { unmockkStatic(party) }
        }
    }

    private fun TestScope.exercise(scenario: String) {
        val c = PlaybackSourceRenewalControllerTest.Harness(this).controller
        val exo = mockk<ExoPlayer>(relaxed = true)
        every { c._exoPlayer } returns exo
        every { c.currentInternalPlayerEngine } returns InternalPlayerEngine.EXOPLAYER
        every { c.isPartyControlLocked } returns false
        every { c.isPartySynced } returns false
        every { c.partyBaseRate() } returns 1f
        every { c.hasRenderedFirstFrame } returns (scenario == "frame")
        every { c.currentStreamHasVideoTrack } returns true
        every { c.dv7Mode1ForcedStreamUrls } returns mutableSetOf()
        every { c.isInBackground } returns (scenario == "background")
        every { c.currentEpisode } returns (if (scenario == "movie") null else 5)
        every { c.pendingPreviewSeekPosition } returns (if (scenario == "preview") 5000L else null)
        every { exo.playbackState } returns (if (scenario == "buffering") Player.STATE_BUFFERING else Player.STATE_READY)
        every { exo.currentPosition } returns 0L
        every { exo.duration } returns 1397000L
        every { exo.playerError } returns null
        every { exo.isCurrentMediaItemLive } returns (scenario == "live")
        every { exo.isCurrentMediaItemDynamic } returns false
        every { exo.playbackSuppressionReason } returns (if (scenario == "suppressed") 1 else 0)
        every { exo.isPlayingAd } returns (scenario == "ad")
        val stale = mockk<PlaybackHttpAttempt>(relaxed = true)
        every { c.exoHttpAttempt } returns (if (scenario == "stale") stale else null)
        every { c.stallWatchdogJob } returns null
        every { c.pauseOverlayJob } returns null
        every { c.sourceFallbackJob } returns null
        every { c.sourceRenewalJob } returns null
        every { c.liveWindowRecovery } returns null
        var first: Job? = null
        every { c.firstFrameWatchdogJob } answers { first }
        every { c.firstFrameWatchdogJob = any() } answers { first = firstArg() }
        // Simulate a still-armed timeout, without assuming the user's timeout setting.
        val guard = Job()
        every { c.sourceStartupTimeoutJob } returns guard
        var manual = false
        every { c.userPausedManually } answers { manual }
        every { c.userPausedManually = any() } answers { manual = firstArg() }
        var auto = false
        every { c.shouldEnforceAutoplayOnFirstReady } answers { auto }
        every { c.shouldEnforceAutoplayOnFirstReady = any() } answers { auto = firstArg() }
        var playing = true
        every { exo.playWhenReady } answers { playing }
        every { exo.playWhenReady = any() } answers { playing = firstArg() }
        every { exo.isPlaying } answers { playing && exo.playbackState == Player.STATE_READY && exo.playbackSuppressionReason == 0 }
        every { exo.play() } answers { playing = true }
        every { exo.pause() } answers { playing = false }

        c.maybeScheduleFirstFrameWatchdog()
        runCurrent()
        advanceTimeBy(if (scenario in listOf("early", "paused")) 1000L else 15500L)
        runCurrent()
        c.onEvent(PlayerEvent.OnSetPaused(false), false)
        verify(exactly = 0) { exo.play() }
        assertTrue(playing)
        assertTrue(guard.isActive)
        c.onEvent(PlayerEvent.OnPlayPause, false)
        assertTrue(manual)
        assertFalse(playing)
        assertTrue(guard.isCancelled)
        if (scenario != "paused") {
            c.onEvent(if (scenario == "playKey") PlayerEvent.OnSetPaused(false) else PlayerEvent.OnPlayPause, false)
            assertFalse(manual)
        }
        val immediate = playing
        val expected = scenario == "frame" || scenario in listOf("early", "late", "playKey")
        assertEquals(scenario, expected, immediate)
        advanceTimeBy(16000L)
        runCurrent()
        assertEquals(scenario, expected, playing)
        verify(exactly = 0) { exo.prepare() }
    }

    private fun snapshot(pos: Long = 0, video: Int? = 0, audio: Int? = 0, buffered: Long = 45000) =
        VodSample(pos, buffered, buffered - pos, 1397000, 0, 0, 0, video, audio)

    @Test fun readyAtZeroBeforeOrAfterFrameSchedulesOneRetryDecision() {
        for (frame in listOf(false, true)) {
            val detector = EpisodeProgress(15000)
            val events = (0..24).map { detector.step(it * 500L, snapshot(), true, frame) }
            assertEquals(EpisodeProgress.Decision.NOTICE, events[10])
            assertEquals(1, events.count { it == EpisodeProgress.Decision.RETRY })
            assertEquals(EpisodeProgress.Decision.RETRY, events.last())
        }
    }

    @Test fun firstFrameAndSustainedClockRequiredEvenWithDataAvailable() {
        val detector = EpisodeProgress(15000)
        for (i in 0..12) {
            val step = detector.step(i * 500L, snapshot(i * 500L, null, null), true, i >= 11)
            assertEquals(i == 12, step == EpisodeProgress.Decision.STARTED)
        }
    }

    @Test fun tinyPositionChangesCannotCertifyPlayback() {
        val detector = EpisodeProgress(15000)
        for (i in 0..10) assertNotEquals(EpisodeProgress.Decision.STARTED,
            detector.step(i * 500L, snapshot(i.toLong()), true, true))
        assertEquals(EpisodeProgress.Decision.STARTED, detector.step(5500, snapshot(500), true, true))
    }

    @Test fun seeksAndSchedulingGapsCannotActAsStallsOrProgress() {
        val detector = EpisodeProgress(15000)
        for (i in 0..20) detector.step(i * 500L, snapshot(), true, true)
        assertEquals(EpisodeProgress.Decision.WAIT, detector.step(10500, snapshot(21000), true, true))
        assertEquals(EpisodeProgress.Decision.WAIT, detector.step(11000, snapshot(21500), true, true))
        assertEquals(EpisodeProgress.Decision.WAIT, detector.step(50000, snapshot(21500), true, true))
        assertEquals(EpisodeProgress.Decision.WAIT, detector.step(50500, snapshot(), true, true))
        detector.reset()
        assertEquals(EpisodeProgress.Decision.WAIT, detector.step(100000, snapshot(), true, true))
    }

    @Test fun partialOutputAndSlowDownloadsOfferChoiceInsteadOfDestructiveRetry() {
        for (case in listOf("video", "audio", "bytes")) {
            val detector = EpisodeProgress(15000)
            val events = (0..60).map {
                val sample = when (case) {
                    "video" -> snapshot(video = it)
                    "audio" -> snapshot(audio = it)
                    else -> snapshot(buffered = 500L * it)
                }
                detector.step(it * 500L, sample, case != "bytes", false)
            }
            assertFalse(EpisodeProgress.Decision.RETRY in events)
            assertEquals(EpisodeProgress.Decision.ASK, events.last())
        }
    }

    @Test fun noFrameWhileLoadingHonorsStartupDeadline() {
        val detector = EpisodeProgress(20000)
        val results = (0..40).map { detector.step(it * 500L, snapshot(buffered = 0), false, false) }
        assertEquals(1, results.count { it == EpisodeProgress.Decision.RETRY })
        assertEquals(EpisodeProgress.Decision.RETRY, results.last())
    }

    @Test fun sourceBudgetSurvivesReprepareAndResetsOnReplacement() {
        val session = PlaybackRecoverySession()
        session.episode.reopened = true
        session.episode.transition = true
        assertTrue(session.episode.reopened)
        session.reset()
        assertFalse(session.episode.reopened)
        assertFalse(session.episode.transition)
    }

    @Test fun realControllerRecoversSameSourceOnceAndOffersChoiceIfStillStuck() = runTest {
        PlaybackSourceRenewalControllerTest().withMocks {
            val targets = arrayOf("PlayerRuntimeControllerPartyKt", "PlayerRuntimeControllerLifecycleKt",
                "PlayerRuntimeControllerInitializationKt", "PlaybackLogRecorderKt")
                .map { "com.nuvio.tv.ui.screens.player.$it" }.toTypedArray()
            mockkStatic(*targets)
            mockkStatic(SystemClock::class)
            try {
                every { SystemClock.elapsedRealtime() } answers { testScheduler.currentTime }
                val h = PlaybackSourceRenewalControllerTest.Harness(this)
                val c = h.controller
                val session = PlaybackRecoverySession().apply { episode.transition = true }
                val consent = mockk<PlaybackHttpConsent>(relaxed = true)
                val http = mockk<PlaybackHttpAttempt>(relaxed = true)
                val exo = mockk<ExoPlayer>(relaxed = true)
                every { c._exoPlayer } returns exo
                every { c.exoHttpAttempt } returns http
                every { c.playbackHttpConsent } returns consent
                every { consent.isCurrent(http) } returns true
                every { c.currentEpisode } returns 5
                every { c.currentVideoId } returns "fixture-5"
                every { c.contentType } returns "series"
                every { c.discFeatureTitle } returns null
                every { c.playbackRecoverySession } returns session
                every { c.hasRenderedFirstFrame } returns true
                every { c.isPartySynced } returns false
                every { c.pendingPreviewSeekPosition } returns null
                every { c.currentLog() } returns null
                every { c.sourceFallbackJob } returns null
                every { c.sourceStartupTimeoutJob } returns null
                every { c.stallWatchdogJob } returns null
                every { c.sessionLog } returns null
                every { c.streamAutoPlayFallbackStartupTimeoutSeconds } returns 15
                every { c.attemptDiagnostics.current(any()) } returns null
                every { exo.playbackState } returns Player.STATE_READY
                every { exo.isPlaying } returns true
                every { exo.playWhenReady } returns true
                every { exo.playerError } returns null
                every { exo.duration } returns 1397000L
                every { exo.currentPosition } returns 0L
                every { exo.totalBufferedDuration } returns 45000L
                every { exo.bufferedPosition } returns 45000L
                every { exo.videoDecoderCounters } returns null
                every { exo.audioDecoderCounters } returns null
                every { c.releasePlayer(false, false, true) } just Runs
                every { c.reinitializeCurrentStream(false, false) } just Runs
                var choice: RecoveryIntent? = null
                every { c.vodChoiceIntent } answers { choice }
                every { c.vodChoiceIntent = any() } answers { choice = firstArg() }
                val startup = Job()
                every { c.sourceStartupTimeoutJob } returns startup
                every { exo.isCurrentMediaItemLive } returns true
                c.watchEpisodeOpening(exo, http)
                advanceTimeBy(14000)
                assertTrue(startup.isActive)
                assertFalse(session.episode.reopened)
                every { exo.isCurrentMediaItemLive } returns false
                c.watchEpisodeOpening(exo, http)
                advanceTimeBy(10000)
                assertTrue(startup.isCancelled)
                every { c.userPausedManually } returns true
                advanceTimeBy(20000)
                every { c.userPausedManually } returns false
                advanceTimeBy(10000)
                verify(exactly = 0) { c.reinitializeCurrentStream(false, false) }
                advanceTimeBy(3000)
                verify(exactly = 1) { c.reinitializeCurrentStream(false, false) }
                assertTrue(session.episode.reopened)
                c.watchEpisodeOpening(exo, http)
                advanceTimeBy(14500)
                assertEquals(PlaybackWait.CHOICE, h.state.value.playbackWait)
                assertNotNull(choice)
                val resumedAt = testScheduler.currentTime
                every { exo.currentPosition } answers { testScheduler.currentTime - resumedAt }
                advanceTimeBy(3000)
                assertNull(h.state.value.playbackWait)
                verify(exactly = 1) { c.releasePlayer(false, false, true) }
                verify(exactly = 1) { c.reinitializeCurrentStream(false, false) }
                assertTrue(h.switches.isEmpty())
                verify { c.incidents.signal(match { it.startsWith("EPISODE PROGRESS ") }, false) }
                every { exo.currentPosition } returns 0L
                session.reset()
                c.watchEpisodeOpening(exo, http)
                advanceTimeBy(11000)
                every { consent.isCurrent(http) } returns false
                advanceTimeBy(15000)
                verify(exactly = 1) { c.reinitializeCurrentStream(false, false) }
            } finally {
                unmockkStatic(SystemClock::class)
                unmockkStatic(*targets)
            }
        }
    }
}
