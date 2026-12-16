package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.network.MediaConnectionPhase
import com.nuvio.tv.data.local.UsageItem
import com.nuvio.tv.ui.screens.settings.rateText
import com.nuvio.tv.ui.screens.settings.usageVolume
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class C21AttemptSummaryTest {
    @Test fun boundedDetailsAndExactEmissionCounts() {
        for (total in listOf(39,40,41,101,150,500)) {
            var t = 0L
            val record = PlaybackAttemptHistory { t }.open(3,AttemptEngine.MEDIA3,AttemptDns.SYSTEM,"visit")
            val initial = listOf(AttemptEvent.DNS_START,AttemptEvent.DNS_END,AttemptEvent.CONNECT,AttemptEvent.TLS_START,
                AttemptEvent.TLS_END,AttemptEvent.FIRST_RESPONSE,AttemptEvent.READY,AttemptEvent.FIRST_FRAME,AttemptEvent.FIRST_AUDIO_CLOCK)
            initial.forEach { record.event(it,now=++t) }
            val mixed = listOf(AttemptEvent.PAUSE,AttemptEvent.SEEK,AttemptEvent.BUFFERING,AttemptEvent.PLAYING,
                AttemptEvent.LOAD_ERROR,AttemptEvent.LOAD_CANCELED,AttemptEvent.RECOVERY)
            repeat(total-39) { record.event(mixed[it % mixed.size],now=++t) }
            repeat(14) {
                record.event(AttemptEvent.LOADING,now=++t)
                record.event(AttemptEvent.LOADED,now=++t)
            }
            record.event(AttemptEvent.SESSION_EXIT,now=++t)
            val before = record.snapshot(t)
            val details = checkNotNull(before.summary)
            assertEquals(total,details.emitted)
            assertEquals(total,details.counts.values.sum())
            assertEquals(minOf(total,40),before.events.size)
            assertEquals(total-before.events.size,details.omitted)
            assertEquals(14,details.counts[AttemptEvent.LOADING])
            assertEquals(14,details.counts[AttemptEvent.LOADED])
            assertEquals(t,details.clocks.values.sum())
            assertTrue(initial.all { kind -> before.events.any { it.kind == kind } })
            val body = before.events.joinToString("\n") { "${it.atMs} · ${it.kind}" }
            for (cap in listOf(68,100,125,160,225,300)) {
                val pages = com.nuvio.tv.ui.screens.settings.tracePages(body) { it.length.coerceAtMost(cap) }
                assertEquals(body,pages.joinToString("") { body.substring(it.start,it.end) })
                assertTrue(pages.all { it.end - it.start in 1..cap+1 })
            }
            record.close()
            val after = record.snapshot(t)
            record.event(AttemptEvent.PLAYER_ERROR)
            assertEquals(AttemptEvent.CLOSED,after.events.last().kind)
            assertEquals(total+1,record.snapshot(t).summary?.emitted)
        }
    }

    @Test fun failuresAndFourSeeksSurviveEviction() {
        var now = 1000L
        val record = PlaybackAttemptHistory { now }.open(1,AttemptEngine.MEDIA3,AttemptDns.SYSTEM)
        record.network(MediaConnectionPhase.HEADERS,302)
        now += 70
        record.network(MediaConnectionPhase.HEADERS,206)
        now += 40
        record.firstBodyByte()
        record.event(AttemptEvent.PLAYING)
        repeat(6) {
            now+=10
            record.requestSeek(SeekOrigin.STEP,it*1000L,it*1000L+200,SeekSync.EXACT,false)
            now+=15
            record.seekResult(it*1000L+201,SeekOutcome.ADVANCED)
        }
        record.loadFault(++now,TraceResource.UNKNOWN,92,IOException("private"))
        record.event(AttemptEvent.PAUSE,now=++now)
        now += 100
        record.event(AttemptEvent.PLAYING)
        record.event(AttemptEvent.BUFFERING,now=++now)
        now+=45
        record.event(AttemptEvent.PLAYING)
        record.playerFault(++now,2000,IOException("private"))
        record.loadFault(++now,TraceResource.UNKNOWN,94,null)
        repeat(100) { record.event(AttemptEvent.LOADING,now=++now) }
        record.close(true,2000)
        val d = checkNotNull(record.snapshot(now).summary)
        assertEquals(0L,d.firstResponse)
        assertEquals(70L,d.finalHeaders)
        assertEquals(110L,d.firstByte)
        assertEquals(AttemptEvent.LOAD_ERROR,d.firstFailure?.kind)
        assertEquals(AttemptEvent.PLAYER_ERROR,d.lastFailure?.kind)
        assertFalse(d.toString().contains("private"))
        assertEquals(listOf(3,4,5,6),d.seeks.map { it.ordinal })
        assertEquals(5200L,d.seeks.last().to)
        assertEquals(5000L,d.seeks.last().from)
        assertEquals(SeekOutcome.ADVANCED,d.seeks.last().outcome)
        assertEquals(90L,d.clocks[AttemptPhase.SEEKING])
        assertEquals(100L,d.clocks[AttemptPhase.PAUSED])
        assertEquals(45L,d.clocks[AttemptPhase.WAITING])
        assertEquals(now-1000,d.clocks.values.sum())
    }

    @Test fun boundedVisitLinksExpireAndDoNotCrossProfiles() {
        var t = 50L
        val history = PlaybackAttemptHistory { t }
        history.open(5,AttemptEngine.MEDIA3,AttemptDns.SYSTEM,"other").close()
        val first = history.open(1,AttemptEngine.MEDIA3,AttemptDns.CLOUDFLARE,"a12345678")
        first.bindVisit("same")
        first.generation(22)
        first.close()
        val next = history.open(1,AttemptEngine.MEDIA3,AttemptDns.CLOUDFLARE,"a12345678")
        next.bindVisit("same")
        next.generation(23)
        next.event(AttemptEvent.FIRST_FRAME)
        next.close()
        val independent = history.open(1,AttemptEngine.MEDIA3,AttemptDns.CLOUDFLARE,"b12345678")
        independent.bindVisit("different")
        independent.close()
        assertTrue(first.id>1)
        assertEquals("a1234567",history.correlation(1,"same")?.first)
        assertEquals("b1234567",history.correlation(1,"different")?.first)
        assertNull(history.correlation(5,"same"))
        t+=PlaybackAttemptHistory.TTL_MS-1
        assertNotNull(history.correlation(1,"same"))
        t++
        assertNull(history.correlation(1,"same"))
        assertTrue(history.read(1).isEmpty())
    }

    @Test fun replacedPreparationIsDistinctFromALiveReopen() {
        var t = 0L
        val visit = com.nuvio.tv.data.local.UsageVisit("profile","Canal",0)
        val history = PlaybackAttemptHistory { t }
        val live = LivePlaybackTrace()
        fun prepare(index: Int, gen: Long): PlaybackAttemptRecord {
            visit.attempt("A",true)
            return history.open(1,AttemptEngine.MEDIA3,AttemptDns.SYSTEM,"linked",index).also {
                it.bindVisit(visit.id)
                it.generation(gen)
            }
        }
        val first = prepare(1,30)
        first.event(AttemptEvent.LOAD_CANCELED,now=++t)
        first.close()
        val next = prepare(2,31)
        live.beginAttempt(t,31,"linked",next.id)
        next.event(AttemptEvent.FIRST_FRAME,now=++t)
        visit.playing(true,true,t)
        visit.receive(65,10)
        assertTrue(live.snapshot(t)!!.contains("attempts=1"))
        assertEquals(2,visit.snapshot(t).item.attempts)
        assertEquals(2,history.read(1).first().summary?.preparation)
        next.event(AttemptEvent.REOPEN,now=++t)
        next.close()
        live.endAttempt(t)
        val third = prepare(3,31)
        live.beginAttempt(t,31,"linked",third.id)
        visit.receive(35,20)
        assertTrue(live.snapshot(t)!!.contains("attempts=2"))
        third.event(AttemptEvent.CONFIRM_SOURCE,now=++t)
        third.close()
        val fourth = prepare(4,32)
        fourth.event(AttemptEvent.SESSION_EXIT,now=++t)
        fourth.close()
        val item = visit.snapshot(t,true).item
        assertEquals(4,item.attempts)
        assertEquals(100L,item.bytes)
        assertEquals(100L,visit.snapshot(t+10).item.bytes)
        assertEquals(listOf(4,3,2),history.read(1).map { it.summary?.preparation })
        assertNotEquals(visit.id,com.nuvio.tv.data.local.UsageVisit("profile","Canal",t).id)
    }

    @Test fun espnAndObservedRateAreIndependentOfWatchedClock() {
        val item = UsageItem("local",0,"","",true,879728297L,2369000L,2,false,true,2373368L)
        assertEquals("879,73 MB",usageVolume(item.bytes))
        assertEquals("2,97 Mbps",rateText(checkNotNull(item.mbps)))
        assertEquals(8.0,item.copy(bytes=12000000,observedMs=12000,played=8000).mbps!!,0.000001)
        var t = 0L
        val h = PlaybackAttemptHistory { t }
        val open = h.open(1,AttemptEngine.MEDIA3,AttemptDns.SYSTEM)
        t=709
        open.network(MediaConnectionPhase.HEADERS,200)
        t=2423
        open.event(AttemptEvent.FIRST_FRAME)
        t=501281
        open.network(MediaConnectionPhase.DNS_START,null)
        t+=186
        open.network(MediaConnectionPhase.DNS_END,null)
        t=2371797
        open.close()
        val attempt = open.snapshot(t)
        assertEquals(709L,attempt.summary?.firstResponse)
        assertEquals(501467L,attempt.events.first { it.kind==AttemptEvent.DNS_END }.atMs)
        assertEquals(17L,attempt.elapsedMs-746L-2371034L)
        assertEquals(2,item.attempts)
        assertEquals(1,h.read(1).size)
    }
}
