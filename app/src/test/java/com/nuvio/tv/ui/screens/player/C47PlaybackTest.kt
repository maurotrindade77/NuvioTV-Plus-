package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.local.*
import org.junit.Assert.*
import org.junit.Test

class C47PlaybackTest {
    @Test fun attachOnDestinationOnlyWithTimeAndOwnership() {
        for (now in listOf(799L,800L,801L,1599L,1600L)) for (owner in listOf(true,false))
            for (installed in listOf(true,false)) {
                val gate = CheckedOpening(1600L,{ now }) { true }
                val valid = owner && installed && now < 1600L
                assertEquals(now <= 800, HlsSceneProbe.canCommit(1600,now))
                assertEquals(valid,gate.attach(installed,owner))
                assertEquals(valid,gate.confirm(true,10,10))
                assertFalse(gate.confirm(true,10,10))
                if (now < 1600 && owner && !installed) assertEquals("NO_OBSERVER",gate.decision)
            }
    }

    @Test fun noLatePermissionAfterReplacementOrSeek() {
        var current = true
        val gate = CheckedOpening(1600,{ 500 }) { current }
        assertTrue(gate.attach(true,true))
        current = false
        assertFalse(gate.confirm(true,5,5))
        current = true
        assertFalse(gate.confirm(true,5,5))
        assertEquals("CHANGED",gate.decision)
    }

    @Test fun variableDurationsOnlyAdmitAnExactBoundedPartition() {
        val list = listOf(15_000_000L, 3_003_000L, 2_002_000L, 3_003_000L, 3_003_000L, 3_003_000L)
        assertTrue(HlsSceneAudit.hasPartition(list,14_014_000))
        assertFalse(HlsSceneAudit.hasPartition(list,15_000_000))
        assertFalse(HlsSceneAudit.hasPartition(List(9) { 1000 },9000))
        assertFalse(HlsSceneAudit.hasPartition(list + 0L,14_014_000))
    }

    @Test fun preservePairAndWorstWaitUnderPressure() {
        val clock = SourceTiming(3,0)
        clock.attach(4)
        SourceTiming.Phase.entries.forEach { clock.mark(if (it == SourceTiming.Phase.RELEASE) 3 else 4,it,12020) }
        assertTrue(clock.rows().all { it.length <= 200 })
        assertTrue(clock.rows().last().endsWith("PAIR=12020"))
        val ring = PlaybackContext()
        ring.event(LogFact(0,1,"START FRAME"))
        ring.event(LogFact(1,1,"READY waitMs=7233 bufferMs=3000"))
        repeat(200) { ring.event(LogFact(it+2L,1,"LOAD cause=unknown")) }
        assertEquals(96,ring.events().size)
        assertEquals("START FRAME",ring.events().first().detail)
        assertTrue(ring.events()[1].detail.contains("7233"))
    }

    @Test fun errorClassificationDoesNotInventHttpStatusOrCopyExceptionText() {
        val t = PlaybackTraceFailure.classify(java.io.IOException(java.io.EOFException("secret")))
        assertEquals(TraceCause.EARLY_EOF,t.cause)
        assertNull(t.http)
        assertFalse(t.describe().contains("secret"))
        assertEquals(TraceCause.UNKNOWN,PlaybackTraceFailure.classify(java.io.IOException("502")).cause)
    }
}
