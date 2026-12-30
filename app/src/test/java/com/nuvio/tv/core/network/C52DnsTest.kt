package com.nuvio.tv.core.network

import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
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
import org.xbill.DNS.Type

class C52DnsTest {
    private val unexpectedSystemDns = Dns { error("DoH must never fall back to system DNS") }

    @Test fun newCallersWaitForTheReplacementAndShareOneLookup() {
        val families = AtomicInteger()
        val instances = AtomicInteger()
        val started = CountDownLatch(8)
        val next = CloudflareDns({ _, wire, _, _ ->
            families.incrementAndGet()
            dnsReply(wire, lastOctet = 12)
        }, now = { 0L })
        val session = AppDns.Session(true, unexpectedSystemDns, createResolver = {
            instances.incrementAndGet()
            next
        }, now = { 0L })
        session.networkChanged(false)
        val callers = List(8) {
            dnsCaller {
                started.countDown()
                session.dns.lookup(DNS_TEST_HOST)
            }
        }
        try {
            started.awaitDns()
            assertThrows(TimeoutException::class.java) { callers.first().get(50, TimeUnit.MILLISECONDS) }
            assertEquals(0, instances.get())
            session.networkChanged()
            for (caller in callers) {
                val addresses = caller.dnsResult()
                assertEquals(2, addresses.size)
                assertTrue(addresses.all { it.address.last() == 12.toByte() })
            }
            assertEquals(1, instances.get())
            assertEquals(2, families.get())
        } finally {
            session.networkChanged()
            next.close()
        }
    }

    @Test fun lostRouteDoesNotCreateResolversOrRenewTheGracePeriod() {
        val now = AtomicLong(0L)
        val session = AppDns.Session(true, unexpectedSystemDns, createResolver = {
            error("must not allocate a resolver while offline")
        }, now = now::get)
        session.networkChanged(false)
        now.set(900L)
        session.networkChanged(false)
        now.set(1_000L)
        val blocked = dnsCaller {
            repeat(20) {
                assertThrows(CloudflareDns.GenerationLost::class.java) { session.dns.lookup("idle$it.example") }
            }
        }
        blocked.get(2, TimeUnit.SECONDS)
    }

    @Test fun directAddressesAndLoopbackRemainLocalDuringTheGap() {
        val session = AppDns.Session(true, unexpectedSystemDns, createResolver = {
            error("literal and local addresses require no transport")
        }, now = { 0L })
        session.networkChanged(false)
        assertEquals("192.0.2.2", session.dns.lookup("192.0.2.2").single().hostAddress)
        assertTrue(session.dns.lookup("[::1]").single().isLoopbackAddress)
        assertEquals(2, session.dns.lookup("service.LOCALHOST.").count { it.isLoopbackAddress })
    }

    @Test fun diagnosticDuringAnOutageDoesNotIssueDoh() {
        val instances = AtomicInteger()
        val session = AppDns.Session(true, unexpectedSystemDns, createResolver = {
            instances.incrementAndGet()
            error("no transport while offline")
        }, now = { 0L })
        session.networkChanged(false)
        session.test()
        runBlocking {
            withTimeout(5_000L) { session.diagnostic.snapshots.first { it.phase == DnsDiagnostic.Phase.DONE } }
        }
        assertEquals(0, instances.get())
    }

    @Test fun androidModeKeepsItsOwnResolverDuringNetworkTransitions() {
        val expected = InetAddress.getByAddress(byteArrayOf(10, 0, 0, 18))
        val session = AppDns.Session(false, Dns { listOf(expected) },
            createResolver = { error("DoH is disabled") }, now = { 0L })
        session.networkChanged(false)
        assertEquals(listOf(expected), session.dns.lookup(DNS_TEST_HOST))
    }

    @Test fun allRoutesCoolingDownCannotEvictHealthyCachedNames() {
        val now = AtomicLong()
        val queries = AtomicInteger()
        val dns = CloudflareDns({ _, wire, _, _ ->
            queries.incrementAndGet()
            if (now.get() in 1..15000L) throw IOException()
            dnsReply(wire, ttl = 120)
        }, now = now::get)
        try {
            val expected = dns.lookup(DNS_TEST_HOST)
            now.set(1L)
            assertThrows(CloudflareDns.Unavailable::class.java) { dns.lookup("fail.example") }
            assertEquals(10, queries.get())
            now.set(15_000L)
            repeat(300) {
                assertThrows(CloudflareDns.Unavailable::class.java) { dns.lookup("idle$it.example") }
            }
            assertEquals(expected, dns.lookup(DNS_TEST_HOST))
            assertEquals(10, queries.get())
            now.set(15_001L)
            assertEquals(2, dns.lookup("idle0.example").size)
            assertEquals(12, queries.get())
        } finally { dns.close() }
    }

    @Test fun singleFamilyOutageAllowsTheOtherFamilyToResolveFreshNames() {
        val queries = AtomicInteger()
        val dns = CloudflareDns({ _, wire, _, _ ->
            queries.incrementAndGet()
            if (dnsFamily(wire) == Type.AAAA) throw IOException()
            dnsReply(wire)
        }, now = { 0L })
        try {
            assertEquals(1, dns.lookup("one.example").size)
            assertEquals(1, dns.lookup("two.example").size)
            assertEquals(6, queries.get())
        } finally { dns.close() }
    }

    @Test fun unavailableMonitorDoesNotTrapOfflineStartupOrChangeDns() {
        for (failure in listOf(SecurityException(), IllegalStateException())) {
            val count = AtomicInteger()
            val session = AppDns.Session(true, unexpectedSystemDns, createResolver = {
                CloudflareDns({ _, wire, _, _ ->
                    count.incrementAndGet()
                    dnsReply(wire)
                }, now = { 0L })
            }, now = { 0L })
            session.watchNetwork({ false }) {
                session.networkChanged(false)
                throw failure
            }
            assertEquals(0, count.get())
            assertEquals(2, session.dns.lookup(DNS_TEST_HOST).size)
            assertEquals(2, count.get())
            session.networkChanged()
        }
    }

    @Test fun missedAvailabilityUsesOnlyBoundedLocalReadsAfterGrace() {
        val now = AtomicLong()
        val probes = AtomicInteger()
        val sends = AtomicInteger()
        val session = AppDns.Session(true, unexpectedSystemDns, createResolver = {
            CloudflareDns({ _, wire, _, _ ->
                sends.incrementAndGet()
                dnsReply(wire)
            }, now = now::get)
        }, now = now::get)
        session.watchNetwork({ probes.incrementAndGet() == 2 }) { session.networkChanged(false) }
        now.set(1_000L)
        repeat(20) {
            assertThrows(CloudflareDns.GenerationLost::class.java) { session.dns.lookup(DNS_TEST_HOST) }
        }
        assertEquals(1, probes.get())
        assertEquals(0, sends.get())
        now.set(2_000L)
        assertEquals(2, session.dns.lookup(DNS_TEST_HOST).size)
        assertEquals(2, probes.get())
        assertEquals(2, sends.get())
        session.networkChanged()
    }
}
