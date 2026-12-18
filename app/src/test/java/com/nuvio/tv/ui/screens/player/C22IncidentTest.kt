package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.local.*
import org.junit.Assert.*
import org.junit.Test

class C22IncidentTest {
    @Test fun reproduceC21BufferedJump() {
        for (reserve in listOf(0L,500L,1499L,1500L,8000L,30000L)) {
            for (position in listOf(0L,120000L,720000L,899999L)) {
                val result = PlayerStallWatchdogPolicy.evaluate(
                    PlayerStallWatchdogPolicy.Input(position+reserve,position,900000,15000))
                if (reserve>0 && position<899999) assertEquals(minOf(position+reserve+250,899999),
                    (result as PlayerStallWatchdogPolicy.Decision.SeekPastBufferedEdge).targetMs)
            }
        }
    }

    @Test fun incidentFollowsAttemptsAndExpires() {
        val history = mutableListOf<TvIncident>()
        val ring = IncidentRecorder("test",history::add)
        for (n in 0..150) ring.add(n*1000L,"READY", 1, heartbeat=true)
        ring.add(151000,"ERROR",1,true)
        ring.add(152000,"MARK",1,true)
        ring.add(154000,"REOPEN",2)
        ring.add(181000,"OUTPUT",2)
        val record=history.last()
        assertEquals("ERROR",record.reason)
        assertEquals(1,history.map { it.id }.distinct().size)
        assertTrue(record.lines.first().ms>=-120000)
        assertTrue(record.lines.any { it.fact=="MARK" })
        assertEquals(2L,record.lines.last().attempt)
        assertFalse(record.partial)
        assertTrue(record.lines.size<=96)
        val now=record.time
        var data=ToolHistory()
        repeat(6) { data=data.withIncident(record.copy(id=it.toString()),now) }
        assertEquals(3,data.incidents.size)
        assertTrue(data.prune(now+86_400_000L).incidents.isEmpty())
        ring.add(184000,"MARK",3,true)
        ring.finish(185000,"EXIT")
        assertTrue(history.last().partial)
        assertEquals("EXIT",history.last().lines.last().fact)
    }

    @Test fun addonWindowCountsEveryOutcome() {
        val now=1000000000L
        var h=ToolHistory()
        repeat(200) { h=h.withAddon(AddonObservation(now,"1234",ToolStage.SOURCES,ToolOutcome.entries[it%5],100),now) }
        assertEquals(160,h.addons.size)
        assertEquals(32,h.addons.count { it.outcome==ToolOutcome.CANCEL })
        assertTrue(h.prune(now+7*86400000L).addons.isEmpty())
    }

    @Test fun readyProbeIsEvidenceOnly() {
        val p=OutputProbe()
        fun tick(ms:Long,pos:Long=120000,run:Boolean=true,video:Int?=1,audio:Int?=1) =
            p.sample(ms,pos,run,video,audio)
        for(i in 0..12) {
            val r=tick(i*1000L)
            if(i==5) assertEquals("CLOCK_5",r)
            if(i==12) assertEquals("CLOCK_12",r)
        }
        assertNull(tick(13000,90000))
        assertNull(tick(30000))
        assertNull(tick(31000,run=false))
        repeat(20) { assertNull(tick(32000+it*1000L,1000L*it,video=null,audio=null)) }
        p.reset()
        assertNull(tick(100000))
        for(i in 1..4) assertNull(tick(100000+i*1000L,120000L+i))
        assertEquals("CLOCK_5",tick(105000,120001))
    }
}
