package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePlaybackTraceTest {
    @Test fun briefRebufferRemainsAssociatedWithItsAttemptAfterSourceSwitchAndExit() {
        val trace = LivePlaybackTrace()
        trace.beginAttempt(1_000L, 21L, "FênixTV VIP")
        trace.state(1_100L, Player.STATE_BUFFERING, true, 0, 0)
        trace.state(1_500L, Player.STATE_READY, true, 5, 2_000)
        trace.firstFrame(1_510L)
        trace.audioClockAdvanced(1_520L)
        trace.load(2_000L, C.DATA_TYPE_MEDIA, 400)
        trace.state(3_000L, Player.STATE_BUFFERING, true, 1_510, 40)
        trace.state(4_200L, Player.STATE_READY, true, 1_540, 2_000)
        trace.recovery(4_300L, "renewed")
        trace.endAttempt(4_400L)
        trace.beginAttempt(4_500L, 23L, "BestCine VIP")
        trace.state(4_600L, Player.STATE_READY, true, 0, 1_600)
        trace.playIntent(4_800L, false)
        trace.playIntent(5_600L, true)

        val result = checkNotNull(trace.finish(6_000L))
        assertTrue(result.startsWith("live-session elapsedMs=5000 closed=true attempts=2"))
        assertTrue(result.contains("t+2000ms #1 rebuffer-start posMs=1510 aheadMs=40"))
        assertTrue(result.contains("t+3200ms #1 rebuffer-end durationMs=1200 READY"))
        assertTrue(result.contains("#1 recovery=renewed"))
        assertTrue(result.contains("#2 attempt-start addon=BestCine VIP"))
        assertTrue(result.contains("#2 pause-end durationMs=800"))
        assertFalse(result.contains("t+100ms #1 rebuffer-start"))
    }

    @Test fun reportedPlaybackWithNoOutputSignalsStaysUnknown() {
        val trace = LivePlaybackTrace()
        trace.beginAttempt(0, 1, "https://fixture.invalid/private?token=secret")
        trace.state(4_000L, Player.STATE_READY, true, 1_000, 4_000)
        trace.sample(5_000L, 2_000, 4_000, true) { null }
        trace.sample(35_000L, 32_000, 4_000, true) { null }
        val result = checkNotNull(trace.finish(40_000L))
        assertTrue(result.contains("isPlaying=true posMs=32000"))
        assertTrue(result.contains("videoFrames=unknown videoDelta=unknown audioClockAgeMs=unknown"))
        assertFalse(result.contains("https:"))
        assertFalse(result.contains("secret"))
        assertFalse(result.contains("recovery="))
    }

    @Test fun periodicSamplesAreBoundedAndDoNotEvictAnIncident() {
        val trace = LivePlaybackTrace()
        trace.beginAttempt(0, 1, "Fixture")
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
        assertTrue(result.lineSequence().count { " sample " in it } == 96)
    }
}
