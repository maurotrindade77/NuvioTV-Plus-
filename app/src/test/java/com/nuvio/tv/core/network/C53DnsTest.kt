package com.nuvio.tv.core.network

import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class C53DnsTest {
    private val clock = AtomicLong()
    private val calls = AtomicInteger()
    private val system = AtomicInteger()
    private fun session(enabled: Boolean = true) = AppDns.Session(enabled, Dns {
        system.incrementAndGet()
        listOf(InetAddress.getByAddress(byteArrayOf(10, 0, 0, 1)))
    }, createResolver = {
        CloudflareDns({ _, wire, _, _ ->
            calls.incrementAndGet()
            dnsReply(wire)
        }, now = clock::get)
    }, now = clock::get)

    private fun probe(session: AppDns.Session): DnsDiagnostic.Outcome {
        session.test()
        return runBlocking {
            withTimeout(5_000L) {
                val done = session.diagnostic.snapshots.first { it.phase == DnsDiagnostic.Phase.DONE }
                DnsDiagnostic.outcome(done.result)
            }
        }
    }

    @Test fun explicitProbeCanBeTheFirstActionAfterSilentReturn() {
        for (enabled in listOf(true, false)) {
            val session = session(enabled)
            val start = calls.get()
            val localReads = AtomicInteger()
            session.watchNetwork({ localReads.incrementAndGet(); true }) { session.networkChanged(false) }
            try {
                clock.addAndGet(1_000)
                assertEquals(DnsDiagnostic.Outcome.WORKING, probe(session))
                assertEquals(start + 2, calls.get())
                assertEquals(1, localReads.get())
                assertEquals(enabled, session.cloudflareEnabled)
                assertEquals(if (enabled) 2 else 1, session.dns.lookup(DNS_TEST_HOST).size)
                assertEquals(start + if (enabled) 4 else 2, calls.get())
                assertEquals(if (enabled) 0 else 1, system.get())
            } finally { session.networkChanged() }
        }
    }

    @Test fun offlineDiagnosticSharesTheLookupLimitEvenWhenReadingConnectivityFails() {
        val session = session()
        val reads = AtomicInteger()
        session.watchNetwork({
            if (reads.incrementAndGet() == 1) throw SecurityException()
            true
        }) { session.networkChanged(false) }
        try {
            clock.set(999L)
            assertEquals(DnsDiagnostic.Outcome.NO_RESPONSE, probe(session))
            assertEquals(0, reads.get())
            clock.set(1_000L)
            repeat(3) {
                assertEquals(DnsDiagnostic.Outcome.NO_RESPONSE, probe(session))
                assertThrows(CloudflareDns.GenerationLost::class.java) { session.dns.lookup(DNS_TEST_HOST) }
            }
            assertEquals(1, reads.get())
            assertEquals(0, calls.get())
            clock.set(2_000L)
            assertEquals(DnsDiagnostic.Outcome.WORKING, probe(session))
            assertEquals(2, calls.get())
            assertEquals(0, system.get())
        } finally { session.networkChanged() }
    }

    @Test fun stalePositiveReadCannotUndoMoreRecentNetworkLoss() {
        val session = session()
        val entered = CountDownLatch(1)
        val resume = CountDownLatch(1)
        session.watchNetwork({ entered.countDown(); resume.awaitDns(); true }) { session.networkChanged(false) }
        clock.set(1_000L)
        val lookup = dnsCaller { session.dns.lookup(DNS_TEST_HOST) }
        try {
            entered.awaitDns()
            session.networkChanged(false)
            resume.countDown()
            assertTrue(lookup.dnsFailure() is CloudflareDns.GenerationLost)
            assertEquals(0, calls.get())
            assertEquals(0, system.get())
            session.networkChanged()
            assertEquals(2, session.dns.lookup(DNS_TEST_HOST).size)
        } finally {
            resume.countDown()
            session.networkChanged()
        }
    }
}
