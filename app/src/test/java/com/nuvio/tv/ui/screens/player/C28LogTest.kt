package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.local.*
import com.nuvio.tv.ui.screens.settings.playbackLogLines
import com.nuvio.tv.ui.screens.settings.traceSections
import org.junit.Assert.*
import org.junit.Test

class C28LogTest {
    private val log = PlaybackLog(id="demo",visit="usage",version="C27",device="TV",started=100,
        duration=4133672,kind="LIVE",protocol="HLS",end="EXIT",attempts=emptyList(),preparations=1,
        facts=emptyList(),samples=emptyList(),omitted=0,buffers=2,waited=5232,marks=1,recovered=0,
        format="—",decoder="—",audio="—",subtitle="—",dropped=null,underruns=null,
        loads="",resources="",contextPending=false,sequence=2)

    @Test fun historyRejectsOldOrOverwrittenSessions() {
        var raw: String? = "corrupted"
        for (n in 0..6) raw = checkNotNull(PlaybackLogHistory.updated(raw,
            log.copy(id="$n",started=n.toLong(),end=null),100))
        val history = PlaybackLogHistory.read(raw,100)
        assertEquals(listOf("6","5","4","3","2"),history.map { it.id })
        assertNull(PlaybackLogHistory.updated(raw,history.first().copy(sequence=1),100))
        val finished = history.first().copy(sequence=3,end="EXIT")
        raw = PlaybackLogHistory.updated(raw,finished,100)
        assertEquals(finished,PlaybackLogHistory.read(raw,100).first())
        assertNull(PlaybackLogHistory.updated(raw,finished.copy(sequence=4,end=null),100))
        assertTrue(PlaybackLogHistory.read(raw,PlaybackLogHistory.TTL+6).isEmpty())
        assertNull(PlaybackLogHistory.updated(null,log.copy(format="x".repeat(300000)),100))
    }

    @Test fun separateWindowsRetainPrebufferAndThirtySecondsAfterRecovery() {
        val context = PlaybackContext()
        for (i in 0..90) {
            val t = i*1000L
            context.sample(LogSample(t,1,"PLAY",t,123,null,null,0))
            if (i==40) context.event(LogFact(t,1,"USER MARK"),true)
            if (i==44) context.event(LogFact(t,1,"READY"),true)
            if (i==45) repeat(180) { context.event(LogFact(t,1,"LOAD")) }
        }
        assertEquals((10L..74L).map { it*1000 },context.samples().map { it.at })
        assertEquals("USER MARK",context.events().first().detail)
        assertEquals(96,context.events().size)
        assertEquals(86,context.omitted)
    }

    @Test fun repeatedHttpStatusesAreNotEquivalentToPlayerErrors() {
        val a=AttemptAccumulator()
        listOf(302,200,404,404,404,200).forEachIndexed { i,code -> a.headers(i.toLong(),code) }
        val s=a.snapshot(7,0,1)
        assertEquals(6,s.responses)
        assertEquals(3,s.misses)
        assertEquals(1,s.redirects)
        assertEquals(listOf(302,200,404,200),s.recentStatuses)
        assertNull(s.counts[AttemptEvent.PLAYER_ERROR])
    }

    @Test fun cameraPagesNeverResolveAnotherTitleAndDoNotLeakNetworkStrings() {
        val item=UsageItem("usage",100,"Title","Provider",true,123,99,1,false,true)
        fun render(id: String, visible: Boolean) = playbackLogLines(log,item.copy(id=id),visible).joinToString("\n")
        assertTrue("Title" in render("usage",true))
        assertFalse("Title" in render("other",true))
        val hidden=render("usage",false)
        assertFalse("Title" in hidden || "Provider" in hidden || "usage" in hidden)
        assertTrue("5,232 s" in hidden)
        for (value in listOf("https://example.org/path","token=abc","192.168.10.1","Cookie","user@name"))
            assertEquals("—",logToken(value))
        for (cap in listOf(18,64,320,2048)) {
            val pages = traceSections(hidden) { it.length.coerceAtMost(cap) }
            assertEquals(hidden.replace("\u000c",""),pages.joinToString("") { hidden.substring(it.start,it.end) })
            assertTrue(pages.all { it.end-it.start in 1..cap+1 })
        }
    }

    @Test fun longWaitStaysCoveredAndTruncationIsVisible() {
        val context = PlaybackContext()
        context.event(LogFact(0,1,"BUFFER"),true)
        for (i in 0..160) {
            val at = i*1000L
            context.sample(LogSample(at,1,"WAIT",0,20,null,null,0),duringWait=i<=130)
            if (i == 130) context.event(LogFact(at,1,"READY"),true)
        }
        assertEquals((33L..160L).map { it*1000 },context.samples().map { it.at })
        assertEquals(33, context.omitted)
        assertEquals(listOf("BUFFER","READY"),context.events().map { it.detail })
    }

    @Test fun partialVisitRetainsOriginalVersionAndNumericSessionTotals() {
        val partial=log.copy(end=null,contextPending=true,oldResponses=7,oldMisses=4,
            oldErrors=1,oldFailures=3,oldRedirects=2,preparations=11)
        val raw=PlaybackLogHistory.updated(null,partial,100)
        val second=log.copy(id="second",visit="other",version="C28",started=101)
        val retained=PlaybackLogHistory.read(PlaybackLogHistory.updated(raw,second,102),102)
        assertEquals(listOf("C28","C27"),retained.map { it.version })
        assertEquals(partial,retained.last())
        assertEquals(4,retained.last().misses)
        assertEquals(1,retained.last().errors)
        assertEquals(3,retained.last().failures)
        assertEquals(2,retained.last().redirects)
        assertTrue(playbackLogLines(partial,null,false).any { "incompleto" in it })
    }
}
