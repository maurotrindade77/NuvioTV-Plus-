package com.nuvio.tv.data.local

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import com.nuvio.tv.ui.screens.player.UsageOutput
import com.nuvio.tv.ui.screens.settings.rateText

class C20PlaybackUsageTest {
    @Test fun urlAloneIsNotEvidence() {
        val v = UsageVisit("fixture","Test",1000)
        v.attempt(null,true)
        assertFalse(v.snapshot(1).item.measured)
    }

    @Test fun safeNames() {
        assertEquals("A & B", usageLabel("A & B"))
        assertEquals("", usageLabel("https://example.invalid/file"))
        assertEquals("", usageLabel("Test 192.168.1.1"))
    }

    private val monday = LocalDate.of(2024,1,8)
    private fun midnight(date: LocalDate) = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val start = midnight(monday)
    private fun week(vararg gaps: UsageGap, since: Long = start-3*86400000) =
        UsageReport(since,emptyList(),emptyList(),false,gaps.toList())
    private fun UsageReport.status(i: Long) = period(monday.plusDays(i),monday.plusDays(i+1)).state

    @Test fun halfOpenIntervals() {
        var count = 0
        for (a in 0..20) for (b in a..20) for (c in 0..20) for (d in c..20) {
            val expected = (a until b).intersect((c until d).toSet()).isNotEmpty()
            assertEquals(expected,UsageGap(a.toLong(),b.toLong(),UsageReason.PAUSED).intersects(c.toLong(),d.toLong()))
            count++
        }
        assertEquals(53361,count)
    }

    @Test fun sundayPauseAndMondayBoundary() {
        fun pause(a: Long,b: Long) = UsageGap(start+a,start+b,UsageReason.PAUSED)
        val report = week(pause(-300000,300000))
        assertEquals(listOf(UsageState.MEASURED,UsageState.PARTIAL,UsageState.PARTIAL,UsageState.MEASURED),
            (-2L..1).map { report.status(it) })
        assertEquals(UsageState.MEASURED,week(pause(-300000,0),pause(1,1)).status(0))
        assertEquals(UsageState.EMPTY,week(since=start).status(-1))
        assertEquals(UsageState.MEASURED,week(pause(-300000,0),since=start).status(0))
        assertEquals(UsageState.UNKNOWN,week(UsageGap(start-300000,Long.MAX_VALUE,UsageReason.PAUSED)).status(0))
        assertEquals(UsageState.PARTIAL,week(pause(2,5),pause(7,10)).status(0))
    }

    @Test fun partialTenSeconds() {
        val v = UsageVisit("a","test",start)
        v.playing(true,false,0)
        v.receive(4_000_000,start)
        v.pause(true,4000,start+4000)
        v.receive(2_000_000,start+5000)
        v.pause(false,6000,start+6000)
        v.receive(6_000_000,start+9000)
        val item = v.snapshot(12000,true).item
        assertEquals(10_000_000L,item.bytes)
        assertEquals(10000L,item.observedMs)
        assertEquals(10000L,item.played)
        assertNull(item.mbps)
        assertEquals(UsageState.PARTIAL,item.state)
    }

    @Test fun ratesWithoutOverflow() {
        val v = UsageVisit("a","test",start)
        v.observedEmpty()
        val zero = v.snapshot(10000).item
        fun rate(n: Long, ms: Long) = rateText(checkNotNull(zero.copy(bytes=n,observedMs=ms).mbps))
        assertEquals("8,00 Mbps",rate(1000000,1000))
        assertEquals("100,00 Mbps",rate(5000000000,400000))
        assertEquals("< 0,01 Mbps",rate(1,10000))
        assertEquals("0,00 Mbps",rate(0,10000))
        assertNull(zero.copy(observedMs=null).mbps)
        assertNull(zero.copy(observedMs=0).mbps)
        assertNull(zero.copy(measured=false).mbps)
        assertEquals(8e-3,zero.copy(bytes=Long.MAX_VALUE,observedMs=Long.MAX_VALUE).mbps!!,1e-12)
    }

    @Test fun outputRequiresRealEvidence() {
        val out = UsageOutput()
        assertFalse(out.advancing(true,false,true))
        assertFalse(out.advancing(true,true,false))
        out.audio = true
        assertFalse(out.advancing(true,false,false))
        assertTrue(out.advancing(true,true,false))
        assertTrue(out.advancing(true,false,true))
        out.reset()
        assertFalse(out.advancing(true,true,true))
        out.frame = true
        assertTrue(out.advancing(true,false,false))
        assertFalse(out.advancing(false,false,false))
    }

    @Test fun civilDatesAndClockChange() {
        val dec = LocalDate.of(2023,12,31)
        val dates = listOf(dec, dec.plusDays(1),LocalDate.of(2024,2,29), LocalDate.of(2024,3,1))
        val v = UsageVisit("a","test",midnight(dec))
        for (date in dates) v.receive(20,midnight(date))
        v.changeDay(midnight(dates.last())-10000,ZoneId.of("Pacific/Auckland"))
        val b = v.snapshot(200)
        assertEquals(80L,b.days.values.sum())
        assertEquals(dates,b.days.keys.toList())
        assertTrue(b.item.partial)
        assertFalse(dec in b.issues)
        assertNull(b.item.mbps)
    }

    @Test fun uidBoundaries() {
        val a = UidSample(4,10,55,99)
        for (b in listOf(a.copy(boot=5,elapsed=20,rx=200),a.copy(tx=97,elapsed=20),a.copy(rx=30,elapsed=20),
            a.copy(rx=-1,elapsed=20),a.copy(elapsed=5))) assertNull(b.since(a))
        assertNull(a.since(null))
        assertEquals(45L to 1L, a.copy(elapsed=30,rx=100,tx=100).since(a))
    }
}
