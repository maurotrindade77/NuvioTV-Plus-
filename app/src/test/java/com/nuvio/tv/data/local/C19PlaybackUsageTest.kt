package com.nuvio.tv.data.local

import com.nuvio.tv.ui.screens.player.remoteMedia
import com.nuvio.tv.ui.screens.settings.usageVolume
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class C19PlaybackUsageTest {
    private val day = LocalDate.of(2024, 1, 8)
    private val morning = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun case12RetriesAndPause() {
        val visit = UsageVisit("C", "Title", morning)
        for (n in listOf(100,200,300)) {
            visit.attempt("source", true)
            visit.receive(n, morning)
        }
        assertFalse(visit.snapshot(0).confirmed)
        visit.playing(true, false, 10)
        visit.playing(false, false, 40)
        visit.playing(true, false, 100)
        val batch = visit.snapshot(120, true)
        assertTrue(batch.confirmed)
        assertEquals(600L, batch.item.bytes)
        assertEquals(50L, batch.item.played)
        assertEquals(3, batch.item.attempts)
        visit.receive(200, morning)
        assertEquals(600L, visit.snapshot(300).item.bytes)
    }

    @Test fun cases17to19Calendar() {
        val rows = mapOf("2023-01-31" to 1000L, "2023-02-01" to 100L, "2023-12-31" to 20L,
            "2024-01-01" to 3L, "2024-01-08" to 4L)
        val report = UsageReport(0L, rows.map { UsageDay(LocalDate.parse(it.key), it.value, 0, false) },
            emptyList(), false)
        fun sum(from: LocalDate) = report.period(from, day.plusDays(1)).bytes
        assertEquals(4L, sum(day.minusDays(day.dayOfWeek.value - 1L)))
        assertEquals(7L, sum(day.withDayOfYear(1)))
        assertEquals(127L, sum(day.withDayOfMonth(1).minusMonths(11)))
    }

    @Test fun cases21to24CounterContinuity() {
        val base = UidSample(2,100,100,1)
        val next = UidSample(2,150,170,5)
        assertEquals(70L to 4L, next.since(base))
        assertNull(next.copy(boot = 3,rx = 800).since(base))
        assertNull(next.copy(rx = 20).since(base))
        assertNull(next.since(base.copy(rx = -1)))
        assertNull(next.since(null))
        assertNull(next.since(next))
        assertNull(next.copy(tx = -1).since(base))
    }

    @Test fun concurrentSnapshotsAndMidnight() {
        val visit = UsageVisit("D", "Title", morning - 5)
        visit.receive(3, morning - 1)
        val pool = Executors.newFixedThreadPool(6)
        repeat(5) {
            pool.execute { repeat(1000) { visit.receive(1_000_000, morning) } }
        }
        pool.execute { repeat(50) { visit.snapshot(10) } }
        pool.shutdown()
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS))
        val batch = visit.snapshot(20)
        assertEquals(3L, batch.days[day.minusDays(1)])
        assertEquals(5_000_000_000L, batch.days[day])
        assertEquals(5_000_000_003L, batch.item.bytes)
    }

    @Test fun pauseResumeAndHide() {
        val visit = UsageVisit("A", "Film", morning)
        visit.playing(true,false,10)
        visit.receive(1,morning)
        visit.pause(true,30)
        visit.playing(false,false,35)
        visit.receive(100,morning)
        visit.hide()
        visit.pause(false,40)
        visit.receive(4,morning)
        visit.playing(true,false,60)
        val result = visit.snapshot(70,true)
        assertTrue(result.hidden && result.item.partial)
        assertEquals(5L,result.item.bytes)
        assertEquals(30L,result.item.played)
    }

    @Test fun collectionPauseAloneDoesNotPauseVideo() {
        val visit = UsageVisit("A", "Film", morning)
        visit.playing(true,false,10)
        visit.pause(true,30)
        visit.receive(100,morning)
        visit.pause(false,40)
        visit.playing(true,false,60)
        visit.receive(5,morning)
        val result = visit.snapshot(70,true)
        assertTrue(result.item.partial)
        assertEquals(5L,result.item.bytes)
        assertEquals(50L,result.item.played)
    }

    @Test fun privacyAndFormatting() {
        for (host in listOf("127.0.0.1","localhost","[::1]","10.0.0.10","192.168.1.1","172.16.1.1","a.local"))
            assertFalse(host, remoteMedia(host))
        assertTrue(remoteMedia("media.example"))
        assertEquals("",usageLabel("https://example.com/file?token=aaa"))
        assertEquals("",usageLabel("127.0.0.1"))
        assertEquals("7 B",usageVolume(7))
        assertEquals("1,00 MB", usageVolume(1_000_000))
        assertEquals("11,00 GB", usageVolume(11_000_000_000))
    }
}
