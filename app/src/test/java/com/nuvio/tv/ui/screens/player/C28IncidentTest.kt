package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.local.TvIncident
import org.junit.Assert.*
import org.junit.Test

class C28IncidentTest {
    @Test fun firstSignalAfterExpiryCanAlsoStartAnIncident() {
        for (delta in listOf(29_999L, 30_000L, 30_001L, 30_500L, 31_000L)) {
            val saved = mutableListOf<TvIncident>()
            val recorder = IncidentRecorder("test", saved::add)
            recorder.add(100_000, "FIRST", 1, true)
            recorder.add(129_000, "S PLAY", 1, heartbeat = true)
            recorder.add(100_000 + delta, "USER MARK", 1, true)
            recorder.finish(132_000, "EXIT")
            val last = saved.last()
            assertEquals("delay $delta", 1, last.lines.count { it.fact == "USER MARK" && it.ms >= 0 })
            assertEquals(delta > 30_000, last.partial)
            assertEquals(if (delta <= 30_000) "FIRST" else "USER MARK", last.reason)
        }
    }
}
