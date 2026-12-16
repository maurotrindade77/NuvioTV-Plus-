package com.nuvio.tv.ui.screens.player

import org.junit.Assert.*
import org.junit.Test

/** Counterexamples only. Media identity is known to this generator, not to a live HLS client. */
class C21WindowStudyTest {
    private enum class Clock { ALIGNED, VARIANT, RESET, DISCONTINUITY, RETIMED, STALLED }
    private enum class Intent { FOLLOW, PAUSE, SEEK, EXIT, SWITCH }
    private data class Sample(val last: Int, val delta: Int, val latency: Int, val clock: Clock) {
        val first = 30*delta
        val end = first+600
        val startup = end-90+latency
        fun image(clockFrame: Int) = if (clock==Clock.RETIMED) clockFrame-30 else clockFrame
        fun proposed(intent: Intent): Int? {
            if (intent != Intent.FOLLOW || clock != Clock.ALIGNED) return null
            return maxOf(first,last+1).takeIf { it<end }
        }
    }

    @Test fun c21IndependentCounterexamplesAndBoundedWait() {
        var samples = 0
        var repeated = 0
        var skipped = 0
        var retimed = 0
        var uncertain = 0
        var confirmed = 0
        for (last in listOf(569,589,599)) for (delta in listOf(0,1,3,5))
            for (latency in listOf(0,3,12)) for (clock in Clock.entries) {
                val s = Sample(last,delta,latency,clock)
                samples++
                val gap = s.image(s.startup)-last-1
                if (gap<0) repeated++ else if (gap>0) skipped++
                if (clock==Clock.RETIMED && s.startup>last && gap<0) retimed++
                for (intent in Intent.entries.drop(1)) assertNull(s.proposed(intent))
                val target = s.proposed(Intent.FOLLOW)
                if (target == null) uncertain++ else {
                    assertEquals(Clock.ALIGNED,clock)
                    assertEquals(last+1,s.image(target))
                    confirmed++
                }
            }
        assertEquals(216,samples)
        assertTrue(repeated>0 && skipped>0 && retimed>0 && confirmed>0 && uncertain>confirmed)
        assertEquals(630,Sample(599,21,0,Clock.ALIGNED).proposed(Intent.FOLLOW))
        println("study=$samples repeated=$repeated skipped=$skipped retimed=$retimed uncertain=$uncertain confirmed=$confirmed")
    }

    @Test fun c21ReopeningOldPicturesCannotRearmIncidentForever() {
        for ((position,reopened) in listOf(59933 to 51050,59946 to 51051)) {
            val elapsed = 5001
            assertTrue(reopened+elapsed<position)
            val mark = 148830L*3003L+position
            val revisited = 148830L*3003L+reopened+elapsed
            assertFalse(revisited>mark)
            // Test-only comparison. Five seconds can clear the local-progress rule
            // while a bounded two-reopen policy still considers this one incident.
            var stableBudget = 2
            var incidentBudget = 2
            repeat(7) {
                if (stableBudget>0) stableBudget--
                if (incidentBudget>0) incidentBudget--
                if (elapsed>=5000 && elapsed>=2000) stableBudget=2
                if (revisited>mark) incidentBudget=2
            }
            assertEquals(2,stableBudget)
            assertEquals(0,incidentBudget)
        }
    }

    @Test fun c21SlidingClockAndVoluntaryPauseAreNotFaults() {
        val base = 148830L*3003
        assertEquals(1L,148835L*3003+44919-(base+59933))
        val continuity = PlaybackSourceContinuity()
        var previous = -1L
        repeat(60) { index ->
            val sequence=index/4
            val relative=(index%4)*10000L
            val reserve=if (index%2==0) 14999 else 17000
            val picture=sequence*40000L+relative
            assertTrue(picture>previous && reserve>0)
            continuity.observeWindow(1,true,true,true,40000L)
            assertTrue(continuity.confirmsPlayback(true,true,40000L))
            previous=picture
        }
        val tv = PlaybackSourceContinuity()
        tv.observeWindow(1,false,true,true,60060)
        assertFalse(tv.continuousLive)
    }
}
