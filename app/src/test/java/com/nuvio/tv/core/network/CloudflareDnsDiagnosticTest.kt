package com.nuvio.tv.core.network

// Adapted from Nuvio Native Legacy by Mauro Trindade (GPL-3.0), revision 8425838a2.

import com.nuvio.tv.core.network.CloudflareDns.Probe
import com.nuvio.tv.core.network.CloudflareDns.QueryProbe
import org.junit.Assert.assertEquals
import org.junit.Test

class CloudflareDnsDiagnosticTest {
    private val workers = ArrayDeque<() -> Unit>()
    private var probe = Probe(QueryProbe(1, 12), QueryProbe(2, 16), 28)
    private val diagnostic = DnsDiagnostic({ probe }, { workers.addLast(it) })

    private fun assertSnapshot(attempt: Int, phase: DnsDiagnostic.Phase, result: Probe = Probe()) {
        assertEquals(DnsDiagnostic.Snapshot(attempt, phase, result), diagnostic.snapshots.value)
    }

    @Test fun outcomesDistinguishMissingAnswersAndValidEmptyReplies() {
        val cases = mapOf(
            Probe(QueryProbe(1), QueryProbe(2)) to DnsDiagnostic.Outcome.WORKING,
            Probe(QueryProbe(), QueryProbe(4)) to DnsDiagnostic.Outcome.PARTIAL,
            Probe(QueryProbe(1), QueryProbe(-3)) to DnsDiagnostic.Outcome.PARTIAL,
            Probe(QueryProbe(-2), QueryProbe(-2)) to DnsDiagnostic.Outcome.NO_ADDRESSES,
            Probe(QueryProbe(), QueryProbe(-2)) to DnsDiagnostic.Outcome.PARTIAL,
            Probe(QueryProbe(-2), QueryProbe()) to DnsDiagnostic.Outcome.PARTIAL,
            Probe() to DnsDiagnostic.Outcome.NO_RESPONSE
        )
        cases.forEach { (probe, expected) -> assertEquals(expected, DnsDiagnostic.outcome(probe)) }
    }

    @Test fun repeatedTestsClearThePreviousResultAndAdvanceTheAttempt() {
        assertSnapshot(0, DnsDiagnostic.Phase.IDLE)
        diagnostic.start()
        diagnostic.start()
        assertSnapshot(1, DnsDiagnostic.Phase.RUNNING)
        assertEquals(1, workers.size)
        workers.removeFirst().invoke()
        assertSnapshot(1, DnsDiagnostic.Phase.DONE, probe)

        diagnostic.start()
        assertSnapshot(2, DnsDiagnostic.Phase.RUNNING)
        probe = Probe(QueryProbe(0, 1000), QueryProbe(-3, 40), 1040)
        workers.removeFirst().invoke()
        assertSnapshot(2, DnsDiagnostic.Phase.DONE, probe)
    }

    @Test fun aNetworkChangeInvalidatesResultsAndLateCompletions() {
        diagnostic.networkChanged()
        assertSnapshot(0, DnsDiagnostic.Phase.IDLE)
        diagnostic.start()
        diagnostic.networkChanged()
        assertSnapshot(1, DnsDiagnostic.Phase.NETWORK_CHANGED)

        diagnostic.start()
        workers.removeFirst().invoke()
        assertSnapshot(2, DnsDiagnostic.Phase.RUNNING)
        workers.removeFirst().invoke()
        assertSnapshot(2, DnsDiagnostic.Phase.DONE, probe)

        diagnostic.networkChanged()
        assertSnapshot(2, DnsDiagnostic.Phase.NETWORK_CHANGED)
    }
}
