package com.nuvio.tv.core.network

// Adapted from Nuvio Native Legacy by Mauro Trindade (GPL-3.0), revision 8425838a2.

import com.nuvio.tv.core.network.CloudflareDns.Probe
import com.nuvio.tv.core.network.CloudflareDns.QueryProbe
import com.nuvio.tv.core.network.CloudflareDns.QueryState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CloudflareDnsDiagnosticTest {
    private val workers = ArrayDeque<() -> Unit>()
    private val diagnostic = DnsDiagnostic { workers.addLast(it) }

    @Test fun summaryCoversAllSixteenOrderedCombinations() {
        val working = DnsDiagnostic.Outcome.WORKING
        val partial = DnsDiagnostic.Outcome.PARTIAL
        val oneWithoutAddress = DnsDiagnostic.Outcome.ONE_WITHOUT_ADDRESS
        val oneWithoutResponse = DnsDiagnostic.Outcome.ONE_WITHOUT_RESPONSE
        val noAddresses = DnsDiagnostic.Outcome.NO_ADDRESSES
        val noResponse = DnsDiagnostic.Outcome.NO_RESPONSE
        val expected = listOf(
            listOf(working, oneWithoutAddress, oneWithoutResponse, oneWithoutResponse),
            listOf(oneWithoutAddress, noAddresses, partial, partial),
            listOf(oneWithoutResponse, partial, noResponse, noResponse),
            listOf(oneWithoutResponse, partial, noResponse, noResponse),
        )
        for ((i, a) in QueryState.entries.withIndex()) {
            for ((j, aaaa) in QueryState.entries.withIndex()) {
                assertEquals("$a / $aaaa", expected[i][j], DnsDiagnostic.outcome(Probe(QueryProbe(a), QueryProbe(aaaa))))
            }
        }
    }

    @Test fun repeatedTestsClearThePreviousResultAndAdvanceTheAttempt() {
        val probe = Probe(QueryProbe(QueryState.ADDRESSES, "1.1.1.1", 15), QueryProbe(QueryState.TIMEOUT, elapsedMs = 28), 28)
        diagnostic.start { probe }
        diagnostic.start { error("Should not run a second probe") }
        assertEquals(1, workers.size)
        assertEquals(DnsDiagnostic.Snapshot(1, DnsDiagnostic.Phase.RUNNING), diagnostic.snapshots.value)
        workers.removeFirst().invoke()
        assertEquals(DnsDiagnostic.Snapshot(1, DnsDiagnostic.Phase.DONE, probe), diagnostic.snapshots.value)

        diagnostic.start { Probe() }
        assertEquals(DnsDiagnostic.Snapshot(2, DnsDiagnostic.Phase.RUNNING), diagnostic.snapshots.value)
        workers.removeFirst().invoke()
        assertEquals(DnsDiagnostic.Snapshot(2, DnsDiagnostic.Phase.DONE), diagnostic.snapshots.value)
    }

    @Test fun invalidationDropsQueuedAndLateDiagnosticResults() {
        var staleStarted = false
        diagnostic.start { staleStarted = true; Probe() }
        diagnostic.networkChanged()
        assertEquals(DnsDiagnostic.Snapshot(1, DnsDiagnostic.Phase.NETWORK_CHANGED), diagnostic.snapshots.value)
        diagnostic.start {
            diagnostic.networkChanged()
            Probe(QueryProbe(QueryState.ADDRESSES, "1.1.1.1", 5), elapsedMs = 5)
        }
        workers.removeFirst().invoke()
        assertFalse(staleStarted)
        workers.removeFirst().invoke()
        assertEquals(DnsDiagnostic.Snapshot(2, DnsDiagnostic.Phase.NETWORK_CHANGED), diagnostic.snapshots.value)
    }
}
