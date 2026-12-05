package com.nuvio.tv.core.network

import com.nuvio.tv.core.network.CloudflareDns.Family
import com.nuvio.tv.core.network.CloudflareDns.Limits
import com.nuvio.tv.core.network.CloudflareDns.Load
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.xbill.DNS.Message
import org.xbill.DNS.Type

class CloudflareDnsConcurrencyTest {
    @get:Rule val timeout: Timeout = Timeout.seconds(15)

    @Test fun aFastFamilyReturnsAfterTheGracePeriodAndCancelsOnlyTheSlowFamily() {
        for (fastType in listOf(Type.A, Type.AAAA)) {
            val started = CountDownLatch(2)
            val fast = CountDownLatch(1)
            val slow = CountDownLatch(1)
            val cancellations = ConcurrentLinkedQueue<Pair<Int, DohCancellation>>()
            val dns = CloudflareDns(now = ::testDnsTimeMs, send = { _, query, _, cancel ->
                val type = dnsFamily(query)
                cancellations += type to cancel
                started.countDown()
                (if (type == fastType) fast else slow).awaitDns()
                dnsReply(query)
            })
            val lookup = dnsCaller { dns.lookup(DNS_TEST_HOST) }
            try {
                started.awaitDns()
                val start = testDnsTimeMs()
                fast.countDown()
                assertEquals(if (fastType == Type.A) 4 else 16, lookup.dnsResult().single().address.size)
                val elapsed = testDnsTimeMs() - start
                println("JVM partial return, DNS type ${fastType}: ${elapsed} ms after releasing its response")
                assertTrue("Expected the 300 ms grace, recorded $elapsed ms", elapsed in 270..1300)
                assertEquals(listOf(fastType != Type.A, fastType != Type.AAAA),
                    cancellations.sortedBy { it.first }.map { it.second.cancelled })
                assertEquals(Load(0, 0, 0), dns.load())
            } finally {
                fast.countDown()
                slow.countDown()
                dns.close()
            }
        }
    }

    @Test fun anEmptyFamilyDoesNotStartTheEarlyReturnWindow() {
        val empty = CountDownLatch(1)
        val address = CountDownLatch(1)
        val dns = CloudflareDns(now = ::testDnsTimeMs, send = { _, query, _, _ ->
            if (dnsFamily(query) == Type.A) {
                empty.countDown()
                dnsReply(query, empty = true)
            } else {
                address.awaitDns()
                dnsReply(query)
            }
        })
        try {
            val lookup = dnsCaller { dns.lookup(DNS_TEST_HOST) }
            empty.awaitDns()
            assertThrows(TimeoutException::class.java) { lookup.get(400, TimeUnit.MILLISECONDS) }
            address.countDown()
            assertEquals(16, lookup.dnsResult().single().address.size)
        } finally {
            address.countDown()
            dns.close()
        }
    }

    @Test fun bothSlowFamiliesAreCancelledAtTheLogicalDeadline() {
        val started = CountDownLatch(2)
        val unblock = CountDownLatch(1)
        val cancellations = ConcurrentLinkedQueue<DohCancellation>()
        val dns = CloudflareDns(now = ::testDnsTimeMs, send = { _, query, _, cancel ->
            cancellations += cancel
            started.countDown()
            unblock.awaitDns()
            dnsReply(query)
        })
        try {
            val start = testDnsTimeMs()
            val lookup = dnsCaller { dns.lookup(DNS_TEST_HOST, start + 500) }
            started.awaitDns()
            assertTrue(lookup.dnsFailure() is CloudflareDns.Unavailable)
            val elapsed = testDnsTimeMs() - start
            println("JVM logical deadline with two blocked families: $elapsed ms (configured 500 ms)")
            assertTrue(elapsed in 470..1300)
            assertTrue(cancellations.all { it.cancelled })
            assertEquals(Load(0, 0, 0), dns.load())
        } finally {
            unblock.countDown()
            dns.close()
        }
    }

    @Test fun aFastFamilyCanReturnWhenTheRemainingBudgetIsShorterThanTheGrace() {
        val release = CountDownLatch(1)
        val started = CountDownLatch(2)
        val slow = CountDownLatch(1)
        val dns = CloudflareDns(now = ::testDnsTimeMs, send = { _, query, _, _ ->
            started.countDown()
            if (dnsFamily(query) == Type.A) release.awaitDns() else slow.awaitDns()
            dnsReply(query)
        })
        try {
            val deadline = testDnsTimeMs() + 240
            val lookup = dnsCaller { dns.lookup(DNS_TEST_HOST, deadline) }
            started.awaitDns()
            release.countDown()
            assertEquals(4, lookup.dnsResult().single().address.size)
        } finally {
            release.countDown()
            slow.countDown()
            dns.close()
        }
    }

    @Test fun diagnosticUsesParallelWallTimeAndWaitsPastTheLookupGraceWindow() {
        val started = CountDownLatch(2)
        val letARespond = CountDownLatch(1)
        val letAaaaRespond = CountDownLatch(1)
        val dns = CloudflareDns(now = ::testDnsTimeMs, send = { _, query, _, _ ->
            started.countDown()
            (if (dnsFamily(query) == Type.A) letARespond else letAaaaRespond).awaitDns()
            dnsReply(query)
        })
        try {
            val diagnostic = dnsCaller { dns.probe() }
            started.awaitDns()
            assertThrows(TimeoutException::class.java) { diagnostic.get(100, TimeUnit.MILLISECONDS) }
            letARespond.countDown()
            assertThrows(TimeoutException::class.java) { diagnostic.get(400, TimeUnit.MILLISECONDS) }
            letAaaaRespond.countDown()
            val probe = diagnostic.dnsResult()
            assertEquals(DnsDiagnostic.Outcome.WORKING, DnsDiagnostic.outcome(probe))
            assertTrue(probe.a.elapsedMs >= 80)
            assertTrue(probe.aaaa.elapsedMs >= 480)
            assertTrue(probe.elapsedMs in probe.aaaa.elapsedMs..(probe.aaaa.elapsedMs + 100))
            assertTrue(probe.elapsedMs < probe.a.elapsedMs + probe.aaaa.elapsedMs)
        } finally {
            letARespond.countDown()
            letAaaaRespond.countDown()
            dns.close()
        }
    }

    @Test fun burstUsesFourActiveNamesAndTwentyFourQueuedAndSharesQueuedNames() {
        val releases = CountDownLatch(1)
        val started = CountDownLatch(8)
        val requests = ConcurrentLinkedQueue<String>()
        val controlledTime = AtomicLong()
        val dns = CloudflareDns({ _, query, _, _ ->
            val name = Message(query).question.name.toString()
            requests += name
            if (name.startsWith("held")) {
                started.countDown()
                releases.awaitDns()
            }
            dnsReply(query)
        }, now = controlledTime::get)
        try {
            val active = (1..4).map { n -> dnsCaller { dns.lookup("held$n.example") } }
            started.awaitDns()
            val queued = (1..24).map { n -> dnsCaller { dns.lookup("queued$n.example") } }
            waitForDns { dns.load() == Load(4, 24, 28) }
            val shared = dnsCaller { dns.lookup("QUEUED1.example.") }
            waitForDns { dns.load() == Load(4, 24, 29) }
            assertThrows(CloudflareDns.Busy::class.java) { dns.lookup("overflow.example") }
            assertEquals(8, requests.size)
            println("JVM burst load ${dns.load()}, ${requests.size} family calls started")
            releases.countDown()
            (active + queued + shared).forEach { assertEquals(2, it.dnsResult().size) }
            assertEquals(2, requests.count { it == "queued1.example." })
            assertEquals(Load(0, 0, 0), dns.load())
            assertEquals(2, dns.lookup("overflow.example").size)
        } finally {
            releases.countDown()
            dns.close()
        }
    }

    @Test fun expiredQueueEntriesAreTransientAndConsumeTheCallersOwnDeadline() {
        val release = CountDownLatch(1)
        val started = CountDownLatch(2)
        val attempts = ConcurrentLinkedQueue<String>()
        val dns = CloudflareDns(now = ::testDnsTimeMs, send = { _, query, _, _ ->
            val name = Message(query).question.name.toString()
            attempts += name
            if (name.startsWith("held")) {
                started.countDown()
                release.awaitDns()
            }
            dnsReply(query)
        }, limits = Limits(activeNames = 1))
        try {
            val active = dnsCaller { dns.lookup("held.example") }
            started.awaitDns()
            val start = testDnsTimeMs()
            assertThrows(CloudflareDns.Busy::class.java) { dns.lookup(DNS_TEST_HOST, start + 140) }
            val elapsed = testDnsTimeMs() - start
            assertTrue(elapsed in 110..700)
            assertEquals(Load(1, 0, 1), dns.load())
            assertTrue(attempts.none { it == "$DNS_TEST_HOST." })
            val queueStart = testDnsTimeMs()
            assertThrows(CloudflareDns.Busy::class.java) { dns.lookup(DNS_TEST_HOST) }
            val waited = testDnsTimeMs() - queueStart
            println("JVM queue timeout: $waited ms (750 ms queue limit)")
            assertTrue(waited in 720..1300)
            assertEquals(Load(1, 0, 1), dns.load())
            release.countDown()
            assertEquals(2, active.dnsResult().size)
            assertEquals(2, dns.lookup(DNS_TEST_HOST).size)
        } finally {
            release.countDown()
            dns.close()
        }
    }

    @Test fun interruptionPreservesTheFlagWithoutEndingTheSharedLookup() {
        val started = CountDownLatch(2)
        val release = CountDownLatch(1)
        val requests = ConcurrentLinkedQueue<DohCancellation>()
        val dns = CloudflareDns(now = ::testDnsTimeMs, send = { _, query, _, cancel ->
            requests += cancel
            started.countDown()
            release.awaitDns()
            dnsReply(query)
        })
        val interrupted = java.util.concurrent.FutureTask {
            assertThrows(CloudflareDns.Unavailable::class.java) { dns.lookup(DNS_TEST_HOST) }
            Thread.currentThread().isInterrupted
        }
        val caller = thread(isDaemon = true) { interrupted.run() }
        try {
            started.awaitDns()
            val shared = dnsCaller { dns.lookup(DNS_TEST_HOST) }
            waitForDns { dns.load() == Load(1, 0, 2) }
            caller.interrupt()
            assertTrue(interrupted.dnsResult())
            assertFalse(requests.any { it.cancelled })
            release.countDown()
            assertEquals(2, shared.dnsResult().size)
            assertEquals(2, requests.size)
            assertEquals(Load(0, 0, 0), dns.load())
        } finally {
            release.countDown()
            dns.close()
        }
    }

    @Test fun executorRejectionReleasesAdmissionAndLeavesNoCachedFailure() {
        val workers = CloudflareDns.Workers(parallelism = 1, queueSize = 1)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val blocked = FutureTask { started.countDown(); release.awaitDns() }
        val queued = FutureTask { Unit }
        workers.execute(Family.AAAA, blocked)
        started.awaitDns()
        workers.execute(Family.AAAA, queued)
        val dns = CloudflareDns(now = ::testDnsTimeMs, send = { _, wire, _, _ -> dnsReply(wire) }, workers = workers)
        try {
            assertThrows(CloudflareDns.Busy::class.java) { dns.lookup(DNS_TEST_HOST) }
            assertEquals(Load(0, 0, 0), dns.load())
            release.countDown()
            queued.dnsResult()
            assertEquals(2, dns.lookup(DNS_TEST_HOST).size)
        } finally {
            release.countDown()
            dns.close()
            workers.shutdown()
        }
    }

    @Test fun closingDuringSubmissionCancelsTheFlightAndClearsAdmission() {
        val submitting = CountDownLatch(1)
        val continueSubmitting = CountDownLatch(1)
        val closing = CountDownLatch(1)
        val releaseTransport = CountDownLatch(1)
        val workers = CloudflareDns.Workers(newThread = { family, task ->
            if (family == Family.A) {
                submitting.countDown()
                continueSubmitting.awaitDns()
            }
            Thread(task).apply { isDaemon = true }
        })
        val dns = CloudflareDns(now = ::testDnsTimeMs, send = { _, wire, _, _ ->
            releaseTransport.awaitDns()
            dnsReply(wire)
        }, workers = workers)
        try {
            val lookup = dnsCaller { dns.lookup(DNS_TEST_HOST) }
            submitting.awaitDns()
            val close = dnsCaller { closing.countDown(); dns.close() }
            closing.awaitDns()
            continueSubmitting.countDown()
            close.dnsResult()
            assertTrue(lookup.dnsFailure() is CloudflareDns.GenerationLost)
            assertEquals(Load(0, 0, 0), dns.load())
        } finally {
            continueSubmitting.countDown()
            releaseTransport.countDown()
            dns.close()
            workers.shutdown()
        }
    }

    @Test fun repeatedGenerationChangesReuseTheBoundedFamilyWorkers() {
        val aWorkers = AtomicInteger()
        val aaaaWorkers = AtomicInteger()
        val workers = CloudflareDns.Workers(newThread = { family, task ->
            (if (family == Family.A) aWorkers else aaaaWorkers).incrementAndGet()
            Thread(task).apply { isDaemon = true }
        })
        try {
            repeat(16) {
                val started = CountDownLatch(2)
                val release = CountDownLatch(1)
                val dns = CloudflareDns(now = ::testDnsTimeMs, send = { _, query, _, _ ->
                    started.countDown()
                    release.awaitDns()
                    dnsReply(query)
                }, workers = workers)
                try {
                    val lookup = dnsCaller { dns.lookup(DNS_TEST_HOST) }
                    started.awaitDns()
                    dns.close()
                    assertTrue(lookup.dnsFailure() is CloudflareDns.GenerationLost)
                    assertEquals(Load(0, 0, 0), dns.load())
                } finally {
                    release.countDown()
                    dns.close()
                }
            }
            println("JVM 16 generations with blocked calls: ${aWorkers.get()} A and ${aaaaWorkers.get()} AAAA workers created")
            assertTrue(aWorkers.get() in 1..5)
            assertTrue(aaaaWorkers.get() in 1..5)
        } finally {
            workers.shutdown()
        }
    }
}
