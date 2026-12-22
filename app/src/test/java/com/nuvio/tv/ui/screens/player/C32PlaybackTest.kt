package com.nuvio.tv.ui.screens.player

import org.junit.Assert.*
import org.junit.Test

class C32PlaybackTest {
    @Test fun partialDimensionsAreUnknownEvenWhenRendererRemainsFullHd() {
        val log = PlaybackObservation()
        val full = PlaybackObservation.size(1920, 1080)
        assertNull(PlaybackObservation.size(-1, 1080))
        assertNull(PlaybackObservation.size(1920, 0))
        assertEquals("—", log.summary(0))
        assertTrue(log.video(10, full, "SDR", full, false)!!.startsWith("Entrada 1920×1080"))
        assertNull(log.video(20, full, "SDR", full, false))
        val missing = log.video(30, null, "", full, false)!!
        assertTrue(missing.startsWith("Entrada — · Renderer 1920×1080"))
        assertTrue(missing.contains("Última entrada 1920×1080 há 10 ms"))
        assertNull(log.video(40, null, "", full, false))
        assertTrue(log.summary(70).contains("Leitura há 30 ms · Última entrada 1920×1080 há 50 ms"))
        val low = log.video(80, PlaybackObservation.size(1280, 720), "", null, true)!!
        assertTrue(low.startsWith("Entrada 1280×720 · Renderer — · TUNNEL?"))
        assertFalse(low.contains("1080"))
        assertFalse(PlaybackObservation().video(90, null, "", null, false)!!.contains("Última"))
    }

    @Test fun aDuplicateManifestTransferDoesNotAdvanceTheWindowClock() {
        val log = PlaybackObservation()
        assertNull(log.reserve(0, 0, false))
        log.applied(1000, 700, 20, 0, 60_000_000L, false)
        log.received(3200)
        log.applied(3300, 700, 20, 0, 60_000_000L, false)
        assertEquals("HLS loading=false windowLeftMs=161 manifestLoadAgeMs=200 windowChangeAgeMs=2400",
            log.reserve(3400, 59839, false))
        log.applied(3500, 702, 20, 0, 60_000_000L, false)
        assertEquals("HLS loading=true windowLeftMs=93 manifestLoadAgeMs=400 windowChangeAgeMs=100",
            log.reserve(3600, 59907, true))
        log.applied(3700, 702, 20, 0, 60_000_000L, true)
        assertTrue(log.reserve(3700, -1, false)!!.contains("windowLeftMs=—"))
        assertTrue(log.reserve(3700, 0, false)!!.endsWith("windowChangeAgeMs=0"))
        assertNull(PlaybackObservation().reserve(3900, 0, true))
    }
}
