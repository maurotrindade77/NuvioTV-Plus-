package com.nuvio.tv.ui.screens.player

import org.junit.Assert.*
import org.junit.Test

class C44VodPlaybackTest {
    private val player = Any()
    private var now = 0L
    private val seek = VodSeekObservation { now }

    @Test fun impossibleFirstReadyAfterRewindCannotReplaceTheLastPreparedPosition() {
        seek.request(player, 152_288, true, 142_138, SeekSync.PREVIOUS)
        now = 436
        assertNull(seek.observe(player, 142_142, false, false))
        for (at in listOf(699L, 700L, 701L)) {
            now = at
            assertEquals(152_288L, seek.confirmed(player, 142_142))
        }
        // The two PLAY samples are a replay input, not evidence of the actual first READY on TV.
        now = 3_227
        assertNull(seek.observe(player, 180_255, true, false))
        assertEquals(152_288L, seek.confirmed(player, 180_255))
        now = 4_234
        assertNull(seek.observe(player, 181_371, true, false))
        assertEquals(152_288L, seek.confirmed(player, 181_371))
        assertTrue(seek.awaiting(player))
        assertEquals(SeekOutcome.READY, seek.observe(player, 142_000, true, false))
        assertEquals(142_000L, seek.confirmed(player, 142_000))
        assertEquals(SeekOutcome.ADVANCED, seek.observe(player, 142_250, true, false))
        assertFalse(seek.tracks(player))
    }

    @Test fun aJumpBetweenReadyAndAdvanceCannotLeakThroughExitOrASecondCommand() {
        seek.request(player, 152_288, true, 142_138, SeekSync.PREVIOUS)
        now = 500
        assertEquals(SeekOutcome.READY, seek.observe(player, 142_142, true, false))
        now = 700
        assertEquals(142_142L, seek.confirmed(player, 180_255))
        assertNull(seek.observe(player, 180_255, true, false))
        seek.request(player, 180_255, true, 171_430, SeekSync.PREVIOUS)
        assertEquals(142_142L, seek.confirmed(player, 171_430))
        assertEquals(SeekOutcome.PAUSED_READY, seek.observe(player, 170_000, true, true))
        assertEquals(170_000L, seek.confirmed(player, 170_000))
    }

    @Test fun pausedRewindAndEpisodeChangeDoNotRequireAudioOrReuseAnotherCheckpoint() {
        seek.request(player, 152_288, true, 142_138, SeekSync.PREVIOUS)
        assertNull(seek.observe(player, 180_255, true, true))
        now = 60_000
        assertNull(seek.observe(player, 180_255, true, true))
        assertEquals(152_288L, seek.confirmed(player, 180_255))
        assertEquals(SeekOutcome.PAUSED_READY, seek.observe(player, 142_000, true, true))
        assertFalse(seek.tracks(player))
        seek.clear()
        val next = Any()
        seek.request(next, 0, false, 365_879, SeekSync.CLOSEST)
        assertNull(seek.observe(player, 180_255, true, false))
        assertNull(seek.confirmed(next, 365_879))
        assertEquals(SeekOutcome.READY, seek.observe(next, 366_000, true, false))
        assertEquals(366_000L, seek.confirmed(next, 366_000))
    }

    @Test fun delayedObservationAndOtherSyncModesPreserveLegitimatePositions() {
        seek.request(player, 152_288, true, 142_138, SeekSync.PREVIOUS)
        now = 10_160
        assertEquals(SeekOutcome.READY, seek.observe(player, 152_298, true, false))
        for (sync in listOf(SeekSync.NEXT, SeekSync.CLOSEST, SeekSync.EXACT)) {
            seek.request(player, 152_288, true, 179_900, sync)
            assertEquals(SeekOutcome.READY, seek.observe(player, 180_000, true, false))
            assertEquals(180_000L, seek.confirmed(player, 180_000))
        }
    }

    @Test fun briefEpisodeClockWaitRecoversAndItemChangeRestartsEvidence() {
        val progress = EpisodeProgress(15_000)
        fun sample(position: Long, item: Int = 0) =
            VodSample(position, position + 5_692, 5_692, 1_400_000, 0, item, 0, null, null)
        for (i in 0..9) {
            assertEquals(EpisodeProgress.Decision.WAIT, progress.step(i * 500L, sample(365_879), false, false))
        }
        assertEquals(EpisodeProgress.Decision.NOTICE, progress.step(5_000, sample(365_888), true, true))
        assertEquals(EpisodeProgress.Decision.STARTED, progress.step(5_502, sample(366_305), true, true))
        assertEquals(EpisodeProgress.Decision.WAIT, progress.step(6_002, sample(366_805, 1), true, true))
    }
}
