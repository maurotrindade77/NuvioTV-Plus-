package com.nuvio.tv.ui.screens.player

import org.junit.Assert.*
import org.junit.Test

class C22RecoveryIntentTest {
    @Test fun lateResolutionAfterCommandsOrOriginalFrameIsRejected() {
        for (position in listOf(91000, 151000)) {
            val serial = 1
            val afterSeek = serial + 1
            assertFalse(canContinueRecovery(afterSeek == serial, position > 120000, false, false))
        }
        assertFalse(canContinueRecovery(true, false, true, true))
        assertFalse(canContinueRecovery(true, true, false, false))
        assertTrue(canContinueRecovery(true, false, false, true))
    }
    @Test fun interruptedTx3IntervalDoesNotAccumulateAsOneStall() {
        val threshold = 15_000L
        val paused = 9260L
        val before = 8458L
        val after = 1549L
        assertEquals(19267L,paused+before+after)
        for (duration in listOf(before,after)) {
            val decision = PlayerStallWatchdogPolicy.evaluate(
                PlayerStallWatchdogPolicy.Input(120000,120000,900000,duration,threshold))
            assertEquals(PlayerStallWatchdogPolicy.Decision.KeepWaiting,decision)
        }
        val probe = OutputProbe()
        for (second in 0..16) {
            val time = minOf(second*1000L,15014L)
            assertNull(probe.sample(time,120000+time,true,second*24,second*48))
        }
    }

    @Test fun singleOutputAndInvalidSamplesRemainObservations() {
        for (video in listOf(true,false)) {
            val probe = OutputProbe()
            val alerts = (0..10).mapNotNull { n ->
                probe.sample(n*1000L,n*1000L,true,if (video) 1 else n,if (video) n else 1)
            }
            assertEquals(listOf(if (video) "VIDEO_UNCERTAIN" else "AUDIO_UNCERTAIN"),alerts)
            probe.reset()
            assertNull(probe.sample(22000,0,true,null,null))
            assertNull(probe.sample(42000,0,true,null,null))
            assertNull(probe.sample(43000,0,false,null,null))
        }
    }

    @Test fun compareWithCheckpointInsteadOfLastPoll() {
        for (ms in -1L..1L) assertFalse(usefulProgress(120000+ms,128000-ms,120000,128000))
        assertTrue(usefulProgress(120000,128250,120000,128000))
        assertTrue(usefulProgress(120250,128000,120000,128000))
    }
}
