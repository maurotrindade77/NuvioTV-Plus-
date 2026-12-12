package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePlaybackTraceTest {
    @Test fun segmentAndActiveWorkBelongToOneAttemptOnly() {
        val trace = LivePlaybackTrace()
        trace.beginAttempt(0, 1)
        trace.appliedPlaylist(1, 42, 748503, 0, 4, 8250)
        trace.started(12, C.DATA_TYPE_MEDIA, 2)
        trace.finished(12, 101, true)
        trace.started(13, C.DATA_TYPE_MANIFEST, 200)
        val point = trace.point(-1, 117, -1034, 400).describe()
        assertTrue(point.contains("windowMs=8250"))
        assertTrue(point.contains("lastSegment=#12 ageMs=299"))
        assertTrue(point.contains("inFlight=1"))
        assertTrue(point.contains("#13 ageMs=200"))
        trace.beginAttempt(401, 2)
        trace.finished(13, 402, true)
        assertTrue(trace.point(-1, 0, null, 403).describe().contains("lastSegment=unknown inFlight=0"))
    }

    @Test fun briefRebufferRemainsAssociatedWithItsAttemptAfterSourceSwitchAndExit() {
        val trace = LivePlaybackTrace()
        trace.beginAttempt(1_000L, 21L)
        trace.state(1_100L, Player.STATE_BUFFERING, true, 0, 0)
        trace.state(1_500L, Player.STATE_READY, true, 5, 2_000)
        trace.firstFrame(1_510L)
        trace.audioClockAdvanced(1_520L)
        trace.load(2_000L, C.DATA_TYPE_MEDIA, 400)
        trace.state(3_000L, Player.STATE_BUFFERING, true, 1_510, 40)
        trace.state(4_200L, Player.STATE_READY, true, 1_540, 2_000)
        trace.recovery(4_300L, "renewed")
        trace.endAttempt(4_400L)
        trace.beginAttempt(4_500L, 23L)
        trace.state(4_600L, Player.STATE_READY, true, 0, 1_600)
        trace.playIntent(4_800L, false)
        trace.playIntent(5_600L, true)

        val result = checkNotNull(trace.finish(6_000L))
        assertTrue(result.startsWith("live-session elapsedMs=5000 closed=true attempts=2"))
        assertTrue(result.contains("t+2000ms #1 rebuffer-start posMs=1510 aheadMs=40"))
        assertTrue(result.contains("t+3200ms #1 rebuffer-end durationMs=1200 READY"))
        assertTrue(result.contains("#1 recovery=renewed"))
        assertTrue(result.contains("#2 attempt-start"))
        assertTrue(result.contains("#2 pause-end durationMs=800"))
        assertFalse(result.contains("t+100ms #1 rebuffer-start"))
    }

    @Test fun reportedPlaybackWithNoOutputSignalsStaysUnknown() {
        val trace = LivePlaybackTrace()
        trace.beginAttempt(0, 1)
        trace.state(4_000L, Player.STATE_READY, true, 1_000, 4_000)
        trace.sample(5_000L, 2_000, 4_000, true) { null }
        trace.sample(35_000L, 32_000, 4_000, true) { null }
        val result = checkNotNull(trace.finish(40_000L))
        assertTrue(result.contains("isPlaying=true posMs=32000"))
        assertTrue(result.contains("videoFrames=unknown videoDelta=unknown audioClockStartAgeMs=unknown"))
        assertFalse(result.contains("https:"))
        assertFalse(result.contains("secret"))
        assertFalse(result.contains("recovery="))
    }

    @Test fun periodicSamplesAreBoundedAndDoNotEvictAnIncident() {
        val trace = LivePlaybackTrace()
        trace.beginAttempt(0, 1)
        trace.state(1, Player.STATE_READY, true, 0, 3_000)
        trace.state(2, Player.STATE_BUFFERING, true, 1, 0)
        trace.state(2_002, Player.STATE_READY, true, 1, 3_000)
        repeat(300) { sample ->
            val now = 5_000L + 30_000L * sample
            trace.sample(now, now, 4_000, true) { sample }
        }
        val result = checkNotNull(trace.finish(10_000_000L))
        assertTrue(result.contains("rebuffer-end durationMs=2000"))
        assertTrue(result.contains("videoFrames=299 videoDelta=1"))
        assertTrue(result.lineSequence().count { " sample " in it } == 98)
    }

    @Test fun audioClockEventAgeAndSourceActionsStayDistinct() {
        val trace = LivePlaybackTrace()
        trace.beginAttempt(0L, 1L)
        trace.state(100L, Player.STATE_READY, true, 0L, 4_000L)
        trace.audioClockAdvanced(200L)
        trace.sample(30_000L, 28_500L, 4_000L, true) { null }
        trace.mark(31_000L, AttemptEvent.RELOAD_SOURCES)
        trace.mark(32_000L, AttemptEvent.CONFIRM_SOURCE)
        trace.mark(33_000L, AttemptEvent.REOPEN)
        trace.endAttempt(33_000L)
        trace.beginAttempt(33_000L, 1L)
        trace.sample(63_000L, 29_000L, 4_000L, true) { null }
        val result = checkNotNull(trace.finish(64_000L))
        assertTrue(result.contains("#1 audio-clock-start-or-resume"))
        assertTrue(result.contains("audioClockStartAgeMs=29800"))
        assertTrue(result.contains("#1 source-list-reload"))
        assertTrue(result.contains("#1 source-confirmed"))
        assertTrue(result.contains("#1 same-source-reopen"))
        assertTrue(result.contains("#2 sample") && result.contains("audioClockStartAgeMs=unknown"))
        assertFalse(result.contains("recovery="))
        assertFalse(result.contains("audio-underrun"))
    }
}
