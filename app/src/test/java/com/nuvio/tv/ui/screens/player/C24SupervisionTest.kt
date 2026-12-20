package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import com.nuvio.tv.ui.screens.player.VodSupervision.Action
import org.junit.Assert.*
import org.junit.Test

class C24SupervisionTest {
    private val empty = VodSample(863208,863208,0,2400000,0,0,-1,null,null)

    private fun trace(first: VodSample = empty, next: (Int) -> VodSample): List<Pair<Int,Action>> {
        val watch = VodSupervision(0,first)
        val result = mutableListOf<Pair<Int,Action>>()
        for (sec in 1..55) {
            val decision = watch.step(1000L*sec,next(sec))
            if (decision != Action.WAIT) result.add(sec to decision)
            if (decision != Action.WAIT && decision != Action.NOTICE) break
        }
        return result
    }

    @Test fun drainBeforeAndAfterNotice() {
        for (r in listOf(0L,1L,120L,5000L)) {
            val start = empty.copy(buffered = empty.position+r, total = r)
            for (drain in listOf(12,15,16,21)) {
                val expected = if (r == 0L) 31 else maxOf(31,drain+15)
                assertEquals(listOf(15 to Action.NOTICE,expected to Action.REFER),
                    trace(start) { if (it >= drain) empty else start })
            }
        }
    }

    @Test fun noAutomaticActionOnAmbiguousTimelines() {
        for (start in listOf(empty.copy(duration=empty.position+500),
            empty.copy(duration=C.TIME_UNSET,total=1), empty.copy(total=-1),
            empty.copy(buffered=C.TIME_UNSET), empty.copy(position=C.TIME_UNSET),
            empty.copy(position=Long.MAX_VALUE,buffered=Long.MAX_VALUE),
            empty.copy(total=1),empty.copy(buffered=empty.position+1))) {
            assertEquals(listOf(15 to Action.NOTICE,45 to Action.ASK),trace(start) { start })
        }
        assertEquals(listOf(1 to Action.REASSESS),trace { empty.copy(period=1) })
        assertEquals(listOf(1 to Action.REASSESS),trace { empty.copy(item=2) })
        assertEquals(listOf(1 to Action.REASSESS),trace { empty.copy(position=empty.position+250) })
    }

    @Test fun partialProgressVetoesAutomaticRestartButDoesNotPostponeChoice() {
        val inputs = listOf<(Int)->VodSample>(
            { empty.copy(buffered=empty.position+10L*it) },
            { empty.copy(total=it%2L) },
            { empty.copy(buffered=empty.position+if(it%14==0) 260 else 0) },
            { empty.copy(readEdge=it.toLong()) },
            { empty.copy(video=it) }, { empty.copy(audio=it) }
        )
        for (input in inputs) assertEquals(listOf(15 to Action.NOTICE,45 to Action.ASK), trace(next=input))
    }
}
