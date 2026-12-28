package com.nuvio.tv.core.network

// Adapted from Nuvio Native Legacy by Mauro Trindade (GPL-3.0), revision 8425838a2.

import com.nuvio.tv.core.network.CloudflareDns.QueryState
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.xbill.DNS.Message
import org.xbill.DNS.Rcode
import org.xbill.DNS.Type

class CloudflareDnsTest {
    @get:Rule val dnsClock = DnsElapsedClockRule()

    @Test fun elapsedRealtimeExpiresCachedFamiliesAndCooldownAcrossSuspend() {
        val elapsed = AtomicLong(50_000)
        dnsClock.elapsed = elapsed::get
        assertEquals(50_000L, monotonicDnsMs())
        val routes = ConcurrentLinkedQueue<Pair<Int, Int>>()
        val dns = CloudflareDns({ route, wire, _, _ ->
            val family = dnsFamily(wire)
            routes += route to family
            val host = Message(wire).question.name.toString()
            if (host == "partial.example." && family == Type.AAAA) return@CloudflareDns dnsReply(wire, Rcode.SERVFAIL)
            if (host == "cooldown.example." && family == Type.AAAA) throw ConnectException()
            dnsReply(wire, if (host == "negative.example.") Rcode.NXDOMAIN else Rcode.NOERROR, ttl = 2)
        })
        fun verifyAnswers() {
            assertEquals(2, dns.lookup("positive.example").size)
            assertThrows(UnknownHostException::class.java) { dns.lookup("negative.example") }
            assertEquals(1, dns.lookup("partial.example").size)
        }
        try {
            verifyAnswers()
            val first = routes.size
            assertTrue(routes.contains(0 to Type.AAAA))
            elapsed.addAndGet(1_999)
            verifyAnswers()
            assertEquals(first, routes.size)
            elapsed.incrementAndGet()
            verifyAnswers()
            assertTrue(routes.size > first)
            assertEquals(1, dns.lookup("cooldown.example").size)
            routes.clear()
            assertEquals(1, dns.lookup("new.example").size)
            assertFalse(routes.contains(0 to Type.AAAA))
            routes.clear()
            elapsed.addAndGet(20_000)
            assertEquals(2, dns.lookup("positive.example").size)
            assertTrue(routes.contains(0 to Type.AAAA))
        } finally {
            dns.close()
        }
    }

    @get:Rule val timeout: Timeout = Timeout.seconds(15)

    @Test fun primaryProvidesBothFamiliesWithIpv4FirstAndCacheExpires() {
        val now = AtomicLong()
        val requests = AtomicInteger()
        val dns = CloudflareDns({ route, query, _, _ ->
            assertEquals(0, route)
            requests.incrementAndGet()
            dnsReply(query)
        }, now::get)

        val addresses = dns.lookup(DNS_TEST_HOST)
        assertEquals(listOf(4, 16), addresses.map { it.address.size })
        now.set(2999)
        assertEquals(addresses, dns.lookup("STREAM.example."))
        assertEquals(2, requests.get())
        now.set(3000)
        assertEquals(addresses, dns.lookup(DNS_TEST_HOST))
        assertEquals(4, requests.get())
    }

    @Test fun routesAreTriedInOrderPerFamilyAndReportTheRespondingIp() {
        for (survivingRoute in CloudflareDns.ENDPOINTS.indices) {
            val attempts = ConcurrentLinkedQueue<Pair<Int, Int>>()
            val dns = CloudflareDns({ route, query, timeout, _ ->
                attempts += dnsFamily(query) to route
                assertTrue(timeout in 1..1000)
                if (route < survivingRoute) throw ConnectException()
                dnsReply(query)
            }, { 0L })

            assertEquals(2, dns.lookup(DNS_TEST_HOST).size)
            for (type in listOf(Type.A, Type.AAAA)) {
                assertEquals((0..survivingRoute).toList(), attempts.filter { it.first == type }.map { it.second })
            }
            val probe = dns.probe()
            for (family in listOf(probe.a, probe.aaaa)) {
                assertEquals(QueryState.ADDRESSES, family.state)
                assertEquals(CloudflareDns.ENDPOINTS[survivingRoute], family.route)
                assertEquals(survivingRoute > 0, family.alternate)
            }
        }
    }

    @Test fun transportFailuresAndCooldownDoNotSuppressTheOtherFamily() {
        for (broken in listOf(Type.A, Type.AAAA)) {
            val attempts = ConcurrentLinkedQueue<Pair<Int, Int>>()
            val dns = CloudflareDns({ route, query, _, _ ->
                val type = dnsFamily(query)
                attempts += type to route
                if (type == broken) throw IOException("HTTP 503")
                dnsReply(query)
            }, { 0L })
            assertEquals(1, dns.lookup(DNS_TEST_HOST).size)
            assertEquals(1, dns.lookup("second.example").size)
            assertEquals(listOf(0, 1, 2, 3), attempts.filter { it.first == broken }.map { it.second })
            assertEquals(listOf(0, 0), attempts.filter { it.first != broken }.map { it.second })

            val probe = dns.probe()
            val failed = if (broken == Type.A) probe.a else probe.aaaa
            val received = if (broken == Type.A) probe.aaaa else probe.a
            assertEquals(QueryState.NO_RESPONSE, failed.state)
            assertNull(failed.route)
            assertEquals(CloudflareDns.ENDPOINTS.first(), received.route)
            assertEquals(listOf(0, 1, 2, 3, 0, 1, 2, 3), attempts.filter { it.first == broken }.map { it.second })
        }
    }

    @Test fun diagnosticPreservesDistinctAnswersInWireOrderWithoutExtraLookups() {
        for (count in 0..4) {
            val requests = AtomicInteger()
            val dns = CloudflareDns({ _, wire, _, _ ->
                requests.incrementAndGet()
                val reply = Message(dnsReply(wire, empty = count == 0))
                if (count > 0) for (last in 5 until 5 + count) {
                    val other = Message(dnsReply(wire, lastOctet = last.toByte()))
                    reply.addRecord(other.getSection(org.xbill.DNS.Section.ANSWER).first(), org.xbill.DNS.Section.ANSWER)
                }
                reply.toWire()
            }, { 0L })
            val result = dns.probe()
            assertEquals((5 until 5 + count).map { "10.0.0.$it" }, result.a.addresses)
            assertEquals(count, result.aaaa.addresses.distinct().size)
            assertEquals(result.aaaa.addresses.firstOrNull(), result.aaaa.firstAddress)
            assertEquals(2, requests.get())
        }
    }

    @Test fun repeatedDiagnosticIgnoresTheNameCache() {
        val requests = AtomicInteger()
        val dns = CloudflareDns({ _, query, _, _ ->
            assertEquals("example.com.", Message(query).question.name.toString())
            requests.incrementAndGet()
            dnsReply(query)
        }, { 0L })

        dns.lookup(CloudflareDns.PROBE_HOST)
        repeat(2) {
            val result = dns.probe()
            assertEquals(DnsDiagnostic.Outcome.WORKING, DnsDiagnostic.outcome(result))
            assertEquals("10.0.0.5", result.a.firstAddress)
            assertEquals(java.net.InetAddress.getByAddress(ByteArray(16).also {
                it[0] = 0x20
                it[15] = 5
            }).hostAddress, result.aaaa.firstAddress)
        }
        dns.lookup(CloudflareDns.PROBE_HOST)
        assertEquals(6, requests.get())
    }

    @Test fun wireValidationRejectsWrongIdAndServfailAndTriesTheNextRoute() {
        val dns = CloudflareDns({ route, query, _, _ ->
            when (route) {
                0 -> dnsReply(query).apply { this[0] = (this[0].toInt() xor 1).toByte() }
                1 -> dnsReply(query, Rcode.SERVFAIL)
                else -> dnsReply(query)
            }
        }, { 0L })
        val probe = dns.probe()
        assertEquals("2606:4700:4700::1111", probe.a.route)
        assertEquals("2606:4700:4700::1111", probe.aaaa.route)
    }

    @Test fun emptyAnswersAreValidAndDoNotRetryAlternateRoutes() {
        val attempts = ConcurrentLinkedQueue<Int>()
        val dns = CloudflareDns({ route, query, _, _ ->
            attempts += route
            dnsReply(query, empty = true)
        }, { 0L })

        val probe = dns.probe()
        assertEquals(QueryState.NO_ADDRESSES, probe.a.state)
        assertEquals(QueryState.NO_ADDRESSES, probe.aaaa.state)
        assertEquals("1.1.1.1", probe.a.route)
        assertEquals(listOf(0, 0), attempts.toList())
        val failure = assertThrows(UnknownHostException::class.java) { dns.lookup(DNS_TEST_HOST) }
        assertFalse(failure is CloudflareDns.Unavailable)
    }

    @Test fun emptyWithTimeoutOrTransportErrorDiffersFromAConfirmedNegative() {
        for (error in listOf(SocketTimeoutException(), ConnectException())) {
            val dns = CloudflareDns({ _, query, _, _ ->
                if (dnsFamily(query) == Type.AAAA) throw error
                dnsReply(query, empty = true)
            }, { 0L })
            val probe = dns.probe()
            assertEquals(QueryState.NO_ADDRESSES, probe.a.state)
            assertEquals(if (error is SocketTimeoutException) QueryState.TIMEOUT else QueryState.NO_RESPONSE, probe.aaaa.state)
            assertNull(probe.aaaa.route)
            assertEquals(DnsDiagnostic.Outcome.PARTIAL, DnsDiagnostic.outcome(probe))
            assertThrows(CloudflareDns.Unavailable::class.java) { dns.lookup(DNS_TEST_HOST) }
        }
    }

    @Test fun aPositiveFamilyWinsOverContradictoryNxdomainRegardlessOfFamily() {
        for (positive in listOf(Type.A, Type.AAAA)) {
            val now = AtomicLong()
            val attempts = AtomicInteger()
            val dns = CloudflareDns({ _, query, _, _ ->
                attempts.incrementAndGet()
                dnsReply(query, if (dnsFamily(query) == positive) Rcode.NOERROR else Rcode.NXDOMAIN, ttl = 120)
            }, now::get)
            assertEquals(if (positive == Type.A) 4 else 16, dns.lookup(DNS_TEST_HOST).single().address.size)
            now.set(4999)
            dns.lookup(DNS_TEST_HOST)
            assertEquals(2, attempts.get())
            now.set(5000)
            dns.lookup(DNS_TEST_HOST)
            assertEquals(4, attempts.get())
        }
    }

    @Test fun positiveAndNegativeTtlRespectMaximums() {
        for ((rcode, ttlCap) in listOf(Rcode.NOERROR to 300_000L, Rcode.NXDOMAIN to 60_000L)) {
            val now = AtomicLong()
            val attempts = AtomicInteger()
            val dns = CloudflareDns({ _, query, _, _ ->
                attempts.incrementAndGet()
                dnsReply(query, rcode, ttl = 600)
            }, now::get)
            repeat(3) { round ->
                now.set(listOf(0L, ttlCap - 1, ttlCap)[round])
                if (rcode == Rcode.NXDOMAIN) {
                    val failure = assertThrows(UnknownHostException::class.java) { dns.lookup(DNS_TEST_HOST) }
                    assertFalse(failure is CloudflareDns.Unavailable)
                } else {
                    assertEquals(2, dns.lookup(DNS_TEST_HOST).size)
                }
                assertEquals(if (round == 2) 4 else 2, attempts.get())
            }
        }
    }

    @Test fun cnameTtlBoundsTheResultLifetime() {
        val now = AtomicLong()
        val attempts = AtomicInteger()
        val dns = CloudflareDns({ _, query, _, _ ->
            attempts.incrementAndGet()
            dnsReply(query, ttl = 120, cnameTtl = 2)
        }, now::get)
        for ((time, requests) in listOf(0L to 2, 1999L to 2, 2000L to 4)) {
            now.set(time)
            assertEquals(2, dns.lookup(DNS_TEST_HOST).size)
            assertEquals(requests, attempts.get())
        }
    }

    @Test fun cacheEvictsTheLeastRecentlyUsedNameAbove256Entries() {
        val attempts = AtomicInteger()
        val dns = CloudflareDns({ _, query, _, _ ->
            attempts.incrementAndGet()
            dnsReply(query)
        }, { 0L })
        repeat(256) { dns.lookup("cached$it.example") }
        dns.lookup("cached0.example")
        dns.lookup("new.example")
        assertEquals(514, attempts.get())
        dns.lookup("cached0.example")
        assertEquals(514, attempts.get())
        dns.lookup("cached1.example")
        assertEquals(516, attempts.get())
    }

    @Test fun neitherFamilyRespondingCannotFallbackToSystemDns() {
        val transport = AtomicInteger()
        val system = AtomicInteger()
        val dns = CloudflareDns({ _, _, _, _ ->
            transport.incrementAndGet()
            throw ConnectException()
        }, { 0L })
        val session = AppDns.Session(true, systemDns = {
            system.incrementAndGet()
            throw AssertionError("Unexpected system DNS")
        }, createResolver = { dns }, now = { 0L })

        repeat(2) { assertThrows(CloudflareDns.Unavailable::class.java) { session.dns.lookup("example.com") } }
        assertEquals(8, transport.get())
        assertEquals(0, system.get())
    }

    @Test fun literalsAndLoopbackSkipDnsQueries() {
        val dns = CloudflareDns({ _, _, _, _ -> throw AssertionError("Unexpected DoH request") })
        assertEquals(1, dns.lookup("127.0.0.1").size)
        assertEquals(1, dns.lookup("[::1]").size)
        assertEquals(2, dns.lookup("localhost.").size)
    }
}
