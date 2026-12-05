package com.nuvio.tv.core.network

import com.nuvio.tv.core.network.CloudflareDns.Limits
import com.nuvio.tv.core.network.CloudflareDns.Load
import java.net.ConnectException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xbill.DNS.Message
import org.xbill.DNS.Rcode

class CloudflareDnsNetworkTest {
    @Test fun queuedAndSharedLookupsMoveToTheNewGenerationAndIgnoreLateAnswers() {
        val oldStarted = CountDownLatch(2)
        val oldRelease = CountDownLatch(1)
        val newQueries = ConcurrentLinkedQueue<String>()
        val oldCalls = ConcurrentLinkedQueue<DohCancellation>()
        val old = CloudflareDns(now = ::testDnsTimeMs, send = { _, wire, _, cancel ->
            oldCalls += cancel
            oldStarted.countDown()
            oldRelease.awaitDns()
            dnsReply(wire, lastOctet = 5)
        }, limits = Limits(activeNames = 1))
        val next = CloudflareDns(now = ::testDnsTimeMs, send = { _, wire, _, _ ->
            newQueries += Message(wire).question.name.toString()
            dnsReply(wire, lastOctet = 9)
        })
        val generations = AtomicInteger()
        val session = AppDns.Session(true, now = ::testDnsTimeMs, createResolver = { if (generations.incrementAndGet() == 1) old else next })
        try {
            val a = dnsCaller { session.dns.lookup(DNS_TEST_HOST) }
            oldStarted.awaitDns()
            val shared = dnsCaller { session.dns.lookup("STREAM.example.") }
            val queued = dnsCaller { session.dns.lookup("queued.example") }
            waitForDns { old.load() == Load(1, 1, 3) }
            session.networkChanged()

            (listOf(a, shared, queued).flatMap { it.dnsResult() }).forEach { assertEquals(9.toByte(), it.address.last()) }
            assertEquals(2, generations.get())
            assertEquals(4, newQueries.size)
            assertTrue(oldCalls.all { it.cancelled })
            oldRelease.countDown()
            assertEquals(9.toByte(), session.dns.lookup(DNS_TEST_HOST).first().address.last())
            assertEquals(4, newQueries.size)
            assertThrows(CloudflareDns.GenerationLost::class.java) { old.lookup(DNS_TEST_HOST) }
            assertEquals(Load(0, 0, 0), old.load())
        } finally {
            oldRelease.countDown()
            old.close()
            next.close()
        }
    }

    @Test fun aSecondChangeDuringRetryDoesNotCreateAThirdGeneration() {
        lateinit var session: AppDns.Session
        val instances = AtomicInteger()
        session = AppDns.Session(true, now = ::testDnsTimeMs, createResolver = {
            val instance = instances.incrementAndGet()
            val switched = AtomicInteger()
            CloudflareDns(now = ::testDnsTimeMs, send = { _, _, _, _ ->
                if (switched.incrementAndGet() == 1) session.networkChanged()
                throw ConnectException("generation $instance expired")
            })
        })
        assertThrows(CloudflareDns.GenerationLost::class.java) { session.dns.lookup(DNS_TEST_HOST) }
        assertEquals(2, instances.get())
    }

    @Test fun queueAndReplacementWaitAndRetryShareTheOriginalBudget() {
        val occupied = CountDownLatch(2)
        val oldRelease = CountDownLatch(1)
        val newStarted = CountDownLatch(2)
        val newRelease = CountDownLatch(1)
        val perRoute = ConcurrentLinkedQueue<Long>()
        val old = CloudflareDns(now = ::testDnsTimeMs, send = { _, query, _, _ ->
            occupied.countDown()
            oldRelease.awaitDns()
            dnsReply(query)
        }, limits = Limits(activeNames = 1))
        val next = CloudflareDns(now = ::testDnsTimeMs, send = { _, query, timeout, _ ->
            perRoute += timeout
            newStarted.countDown()
            newRelease.awaitDns()
            dnsReply(query)
        })
        val generations = AtomicInteger()
        val session = AppDns.Session(
            true, now = ::testDnsTimeMs, lookupMs = 850, createResolver = { if (generations.incrementAndGet() == 1) old else next },
        )
        try {
            val active = dnsCaller { old.lookup("held.example") }
            occupied.awaitDns()
            val start = testDnsTimeMs()
            val lookup = dnsCaller { session.dns.lookup(DNS_TEST_HOST) }
            waitForDns { old.load() == Load(1, 1, 2) }
            assertThrows(TimeoutException::class.java) { lookup.get(120, TimeUnit.MILLISECONDS) }
            session.networkChanged(available = false)
            assertTrue(active.dnsFailure() is CloudflareDns.GenerationLost)
            assertThrows(TimeoutException::class.java) { lookup.get(120, TimeUnit.MILLISECONDS) }
            session.networkChanged()
            newStarted.awaitDns()
            assertTrue(lookup.dnsFailure() is CloudflareDns.Unavailable)
            val elapsed = testDnsTimeMs() - start
            println("JVM queue + network wait + retry: $elapsed ms, retry route budgets $perRoute (850 ms logical)")
            assertTrue("Wall time: $elapsed ms", elapsed in 810..1400)
            assertTrue("Route budgets: $perRoute", perRoute.all { it in 1..650 })
            assertEquals(2, generations.get())
        } finally {
            oldRelease.countDown()
            newRelease.countDown()
            old.close()
            next.close()
        }
    }

    @Test fun lostNetworkWithoutReplacementDoesNotStartANewResolver() {
        val started = CountDownLatch(2)
        val release = CountDownLatch(1)
        val dns = CloudflareDns(now = ::testDnsTimeMs, send = { _, query, _, _ ->
            started.countDown()
            release.awaitDns()
            dnsReply(query)
        })
        val generations = AtomicInteger()
        val session = AppDns.Session(true, now = ::testDnsTimeMs, lookupMs = 350, createResolver = {
            generations.incrementAndGet()
            dns
        })
        try {
            val start = testDnsTimeMs()
            val lookup = dnsCaller { session.dns.lookup(DNS_TEST_HOST) }
            started.awaitDns()
            session.networkChanged(available = false)
            assertTrue(lookup.dnsFailure() is CloudflareDns.GenerationLost)
            assertTrue(testDnsTimeMs() - start in 310..1000)
            assertEquals(1, generations.get())
        } finally {
            release.countDown()
            dns.close()
        }
    }

    @Test fun sameGenerationFailuresAndValidNxdomainDoNotTriggerRecovery() {
        for (negative in listOf(true, false)) {
            val instances = AtomicInteger()
            val session = AppDns.Session(true, now = ::testDnsTimeMs, createResolver = {
                instances.incrementAndGet()
                CloudflareDns(now = ::testDnsTimeMs, send = { _, wire, _, _ ->
                    if (negative) dnsReply(wire, Rcode.NXDOMAIN) else throw ConnectException()
                })
            })
            val failure = assertThrows(UnknownHostException::class.java) { session.dns.lookup(DNS_TEST_HOST) }
            assertEquals(!negative, failure is CloudflareDns.Unavailable)
            assertEquals(1, instances.get())
        }
    }

    @Test fun androidDefaultModeDoesNotStartDohUntilAnExplicitDiagnostic() {
        val systemCalls = AtomicInteger()
        val wireCalls = AtomicInteger()
        val instances = AtomicInteger()
        val systemDns = okhttp3.Dns {
            systemCalls.incrementAndGet()
            listOf(InetAddress.getByName("::1"), InetAddress.getByName("127.0.0.1"))
        }
        val session = AppDns.Session(false, systemDns, now = ::testDnsTimeMs, createResolver = {
            instances.incrementAndGet()
            CloudflareDns(now = ::testDnsTimeMs, send = { _, query, _, _ ->
                wireCalls.incrementAndGet()
                dnsReply(query)
            })
        })
        assertEquals("127.0.0.1", session.dns.lookup(DNS_TEST_HOST).first().hostAddress)
        assertEquals(0, instances.get())
        assertEquals(0, wireCalls.get())
        session.test()
        val result = runBlocking {
            withTimeout(5_000) { session.diagnostic.snapshots.first { it.phase == DnsDiagnostic.Phase.DONE } }
        }
        assertEquals(DnsDiagnostic.Outcome.WORKING, DnsDiagnostic.outcome(result.result))
        assertEquals(2, wireCalls.get())
        session.networkChanged()
        assertEquals(DnsDiagnostic.Phase.NETWORK_CHANGED, session.diagnostic.snapshots.value.phase)
        session.dns.lookup(DNS_TEST_HOST)
        assertEquals(2, wireCalls.get())
        assertEquals(2, systemCalls.get())
    }

    @Test fun staleLossAndLinkCallbacksCannotInvalidateTheNewDefaultNetwork() {
        val changes = mutableListOf<Boolean>()
        val monitor = DnsDefaultNetwork("Wi-Fi", "link1", changes::add)
        monitor.available("Ethernet")
        monitor.lost("Wi-Fi")
        monitor.linkChanged("Wi-Fi", "stale")
        monitor.available("Ethernet")
        monitor.linkChanged("Ethernet", "link2")
        assertEquals(listOf(true), changes)
        monitor.linkChanged("Ethernet", "link3")
        monitor.lost("Ethernet")
        monitor.linkChanged("Ethernet", "late")
        assertEquals(listOf(true, true, false), changes)
    }
}
