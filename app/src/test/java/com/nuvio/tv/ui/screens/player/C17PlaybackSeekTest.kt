package com.nuvio.tv.ui.screens.player

import org.junit.Assert.*
import org.junit.Test

class C17PlaybackSeekTest {
    @Test fun rapidRejectedTargetsRetainOnlyLastReadyPosition() {
        val s = VodSeekObservation()
        val a = Any()
        s.request(a,691200,true)
        for (target in listOf(593958L,583531L,575189L,462259L)) {
            s.request(a,target,false)
            assertNull(s.observe(a,target,false,false))
            assertEquals(691200L,s.confirmed(a,target))
        }
        assertEquals(SeekOutcome.READY,s.observe(a,462000,true,false))
        assertEquals(462000L,s.confirmed(a,462000))
        assertNull(s.observe(a,462000,true,false))
        assertEquals(SeekOutcome.ADVANCED,s.observe(a,462005,true,false))
    }

    @Test fun pausedSeekCanCommitAndOldPlayerCannotConfirmAnotherEpisode() {
        val s = VodSeekObservation()
        val a = Any()
        val b = Any()
        s.request(a,720100,true)
        assertEquals(SeekOutcome.PAUSED_READY,s.observe(a,680000,true,true))
        assertEquals(680000L,s.confirmed(a,680000))
        s.request(a,680000,true)
        assertEquals(0L,s.confirmed(b,0))
        s.clear()
        s.request(b,0,false)
        assertNull(s.observe(a,700000,true,false))
        assertNull(s.confirmed(b,700000))
        assertEquals(SeekOutcome.READY,s.observe(b,670000,true,false))
        assertEquals(670000L,s.confirmed(b,670000))
    }
}
