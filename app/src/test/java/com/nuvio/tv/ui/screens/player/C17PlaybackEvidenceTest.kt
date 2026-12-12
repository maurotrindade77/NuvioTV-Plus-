package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import androidx.media3.common.Player
import org.junit.Assert.*
import org.junit.Test

class C17PlaybackEvidenceTest {
    @Test fun boundedNumericTransportAndFirstFailureSurviveLongSession() {
        var now = 10L
        val record = PlaybackAttemptHistory { now }.open(8, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
        record.generation(7)
        record.range(206, "bytes=1-5 cookie=secret", "bytes 1-5/100")
        record.range(206, "bytes=" + "9".repeat(4096) + "-", null)
        assertEquals(1,record.snapshot(10).events.size)
        record.range(206, "bytes=1-5", "bytes 1-5/100")
        record.range(406, "bytes=20-", "bytes 1-5/100 secret")
        record.loadFault(12, TraceResource.MEDIA, 22, java.io.IOException("secret"), bytes=91)
        record.loadFault(50, TraceResource.MEDIA, 22, java.io.IOException("secret"))
        record.loadFault(51, TraceResource.MEDIA, 23, java.io.IOException("secret"))
        val result = record.snapshot(60).toString()
        assertTrue(result.contains("Content-Range=1-5"))
        assertTrue(result.contains("Range=20- Content-Range=?"))
        assertTrue(result.contains("taskErrors=2 sinceErrorMs=38"))
        assertFalse(result.contains("secret"))
        now = 60L
        repeat(5000) { record.event(AttemptEvent.BUFFERING) }
        record.close(true, 77)
        val events = record.snapshot(60).events
        assertEquals(40,events.size)
        assertTrue(events.any { it.metrics?.contains("bytes=91") == true })
        assertEquals(AttemptEvent.CLOSED, events.last().kind)
        assertEquals(AttemptEvent.TERMINAL, events[events.lastIndex-1].kind)
    }

    @Test fun liveBoundariesTrackRealLoadObservationsAndIncompleteExit() {
        val trace = LivePlaybackTrace()
        trace.beginAttempt(0,1)
        trace.firstFrame(12)
        trace.state(20,Player.STATE_READY,true,2,26000)
        trace.reserve(20,26000,true)
        trace.started(2,C.DATA_TYPE_MEDIA,21,C.TRACK_TYPE_AUDIO)
        trace.observedBytes(2,4096)
        trace.reserve(15000,11000,true)
        trace.reserve(22000,4000,true)
        val result = checkNotNull(trace.finish(24000))
        assertTrue(result.contains("reserve 26000->11000"))
        assertTrue(result.contains("reserve 11000->4000"))
        assertTrue(result.contains("audio#2 ageMs=21979 lastObservedBytes=4096"))
        assertTrue(result.contains("observation=incomplete"))
    }
}
