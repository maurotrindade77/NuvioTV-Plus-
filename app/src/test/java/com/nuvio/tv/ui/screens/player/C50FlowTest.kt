package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.local.LogFact
import com.nuvio.tv.data.local.LogSample
import com.nuvio.tv.data.local.PlaybackContext
import com.nuvio.tv.data.local.PlaybackLog
import com.nuvio.tv.data.local.PlaybackLogHistory
import com.nuvio.tv.ui.screens.settings.playbackLogLines
import org.junit.Assert.*
import org.junit.Test

class C50FlowTest {
    private val events = mutableListOf<LogFact>()
    private val probe = VodFlowDiagnostics { at, label -> events.add(LogFact(at, 1, label)) }
    private fun play(at: Long, pos: Long = at, video: Int? = 20, audio: Int? = 40) =
        LogSample(at, 1, "PLAY", pos, 12_000, video, audio, 4096)

    @Test fun onlyClosedShortWaitWithKnownEndpointsIsMarked() {
        probe.ready(300)
        probe.buffer(500, 100)
        probe.ready(500)
        probe.buffer(1000, 100)
        probe.ready(4001)
        probe.buffer(5000, 0)
        probe.ready(5150)
        probe.ready(5500)
        assertEquals(listOf(LogFact(5150, 1, "FLOW SHORT ms=150 beforeMs=0")), events)
        probe.buffer(36_000, 12_000)
        probe.ready(39_000)
        assertEquals("FLOW SHORT ms=3000 beforeMs=12000", events.last().detail)
    }

    @Test fun pauseSeekOrTrackChangeCancelsAndSuppressesLateEvidence() {
        probe.buffer(1000, 100)
        probe.interrupt(1200)
        probe.ready(2800)
        probe.interrupt(3000)
        probe.buffer(3100, 0)
        probe.ready(5500)
        probe.drops(6000, 50, 2000)
        probe.interrupt(6100)
        probe.underrun(7500)
        assertTrue(events.isEmpty())
        probe.underrun(7600)
        assertEquals("FLOW AUDIO UNDERRUN", events.single().detail)
    }

    @Test fun noticesShortDivergenceButNeverInfersFrozenPictureFromAnUnknownCounter() {
        for (i in 0..3) probe.sample(play(i*1000L, audio = 100 + i), 0)
        assertTrue(events.single().detail.startsWith("FLOW VIDEO ms=2000 "))
        for (i in 4..6) probe.sample(play(i*1000L, video = 100 + i), 0)
        assertTrue(events.last().detail.startsWith("FLOW SOUND ms=2000 "))
        for (i in 7..9) probe.sample(play(i*1000L, pos = 7000), 0)
        assertTrue(events.last().detail.startsWith("FLOW QUIET ms=2000 "))
        for (i in 10..80) probe.sample(play(i*1000L, pos = 7000, video = null, audio = 120 + i), null)
        assertEquals(3, events.size)
    }

    @Test fun pumpingOutputMovingClockOrIrregularSamplingCannotConfirmQuietPlayback() {
        for (i in 0..8) probe.sample(play(1000L*i, pos = 0, video = 10*i, audio = 5*i), 0)
        for (i in 9..15) probe.sample(play(1000L*i), 0)
        for (i in 16..25) probe.sample(play(1000L*i, pos = 123).copy(state = "BUFFER"), 0)
        for (i in 10..15) probe.sample(play(3000L*i, pos = 500), 0)
        for (i in 46..50) probe.sample(play(1000L*i, pos = 500).copy(attempt = i.toLong()), 0)
        for (i in 51..55) probe.sample(play(1000L*i, pos = 500, video = 100-i), 0)
        assertTrue(events.isEmpty())
    }

    @Test fun rateLimitsBurstsFromCountersAndDelayedBatchNotificationsTogether() {
        probe.drops(1000, 2, 100)
        probe.drops(5000, 50, 5000)
        probe.sample(play(6000), 12)
        probe.sample(play(7000), 15)
        probe.drops(7200, 12, 1300)
        probe.drops(9000, 4, 600)
        assertEquals("FLOW DROPS n=3 ms=1000", events.single().detail)
        probe.drops(37_000, 5, 500)
        probe.underrun(37_001)
        repeat(800) { probe.underrun(37_100L + it) }
        assertEquals(3, events.size)
        assertEquals("FLOW AUDIO UNDERRUN", events.last().detail)
    }

    @Test fun burstContextSurvivesNoiseWithoutOverwritingProtectedEvidence() {
        val context = PlaybackContext()
        val probe = VodFlowDiagnostics { at, label -> context.event(LogFact(at, 1, label), true) }
        for (i in 0..50) context.sample(play(i*1000L))
        context.event(LogFact(50_000, 1, "USER MARK"), true)
        probe.underrun(50_000)
        for (i in 51..210) {
            context.sample(play(i*1000L), duringWait = true)
            context.event(LogFact(i*1000L, 1, "FORMAT x"))
        }
        assertTrue(context.samples().any { it.at == 49_000L })
        assertTrue(context.samples().any { it.at == 51_000L })
        assertTrue(context.events().any { it.detail == "FLOW AUDIO UNDERRUN" })
        assertTrue(context.events().any { it.detail == "USER MARK" })
        assertEquals(96, context.events().size)
        assertEquals(128, context.samples().size)

        val full = PlaybackContext()
        repeat(96) { full.event(LogFact(it.toLong(), 1,"START $it")) }
        full.event(LogFact(100, 1, "FLOW AUDIO UNDERRUN"), true)
        assertTrue(full.events().all { it.detail.startsWith("START ") })
        assertEquals(1, full.omitted)
    }

    @Test fun observablesRoundTripInExistingLogAndDoNotRevealTheVisit() {
        probe.buffer(1000, 5000)
        probe.ready(2000)
        val log = PlaybackLog(id="id",visit="secretVisit",version="C50",device="TV",started=100,
            duration=3000,kind="EP",protocol="HLS",end="EXIT",attempts=emptyList(),preparations=1,
            facts=events,samples=emptyList(),omitted=0,buffers=1,waited=1000,marks=0,recovered=0,
            format="—",decoder="—",audio="—",subtitle="—",dropped=null,underruns=null,
            loads="",resources="",contextPending=true,sequence=1)
        val saved = PlaybackLogHistory.read(PlaybackLogHistory.updated(null, log, 5000),5000).single()
        val text = playbackLogLines(saved, null, false).joinToString("\n")
        assertEquals(log, saved)
        assertTrue(text.contains("Último indício em 00:00:02 · Espera breve"))
        assertTrue(text.contains("FLOW SHORT ms=1000 beforeMs=5000"))
        assertFalse(text.contains("secretVisit"))
    }
}
