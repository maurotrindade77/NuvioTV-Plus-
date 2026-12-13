package com.nuvio.tv.core.network

import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.xbill.DNS.*

class CloudflareDnsC18Test {
    @get:Rule val clock = DnsElapsedClockRule()

    private fun age(ttl: Long, headers: List<String>, expected: Long, alias: Long? = null,
        negative: Boolean = false, noSoa: Boolean = false, aaaaAge: String? = null, nodata: Boolean = false) {
        val time=AtomicLong(10000)
        val client=OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).build()
        MockWebServer().use { server ->
            server.dispatcher = object: Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val wire = request.body.readByteArray()
                    val answer = if (!negative) dnsReply(wire,ttl=ttl,cnameTtl=alias) else {
                        val msg = Message(dnsReply(wire,code=if (nodata) Rcode.NOERROR else Rcode.NXDOMAIN,empty=true))
                        msg.removeAllRecords(Section.AUTHORITY)
                        val zone=Name.fromString("example.")
                        if (!noSoa) msg.addRecord(SOARecord(zone,DClass.IN,ttl,zone,zone,1,1,1,1,70),Section.AUTHORITY)
                        msg.toWire()
                    }
                    return MockResponse().setHeader("Content-Type","application/dns-message")
                        .setBody(Buffer().write(answer)).apply {
                            val ages=if (dnsFamily(wire)==Type.AAAA && aaaaAge!=null) listOf(aaaaAge) else headers
                            ages.forEach { addHeader("Age",it) }
                        }
                }
            }
            val url=server.url("/dns-query").toString()
            val resolver=CloudflareDns(exchange=DohSender { _,wire,timeout,cancel ->
                CloudflareDohTransport.executeDoh(client,url,wire,timeout,cancel)
            }, now=time::get)
            fun lookup() {
                if (negative) assertThrows(UnknownHostException::class.java) { resolver.lookup(DNS_TEST_HOST) }
                else assertEquals(2,resolver.lookup(DNS_TEST_HOST).size)
            }
            lookup()
            assertEquals(2,server.requestCount)
            if (expected > 0) {
                time.addAndGet(expected*1000-1)
                lookup()
                assertEquals(2,server.requestCount)
                time.incrementAndGet()
            }
            lookup()
            println("TTL=$ttl age=$headers expected=$expected negative=$negative sends="+server.requestCount)
            assertEquals(4,server.requestCount)
            resolver.close()
        }
    }

    @Test fun deductAgeOnce() = age(60,listOf("45"),15)
    @Test fun capAfterAge() = age(600,listOf("250"),300)
    @Test fun zeroDoesNotCache() {
        age(60,listOf("60"),0)
        age(60,listOf("80"),0)
        age(0,emptyList(),0)
        age(150,listOf("999999999999999999999999"),0)
    }
    @Test fun independentFamiliesAndAliases() {
        age(80,listOf("25"),15,alias=40)
        age(60,listOf("10"),5,aaaaAge="55")
    }
    @Test fun ageFieldSyntax() {
        age(150,emptyList(),150)
        age(150,listOf("0"),150)
        age(150,listOf("invalid"),150)
        age(150,listOf("-9"),150)
        age(150,listOf("0.5"),150)
        age(150,listOf("10","30"),140)
        age(150,listOf("10, 30"),140)
    }
    @Test fun soaUsesMinimumBeforeDeduction() {
        age(120,listOf("30"),40,negative=true)
        age(120,listOf("30"),40,negative=true,nodata=true)
        age(120,listOf("30"),0,negative=true,noSoa=true)
        age(25,listOf("20"),5,negative=true)
    }

    @Test fun eligibleAtFifteenSeconds() {
        val time=AtomicLong(0)
        val sent=AtomicInteger()
        val dns=CloudflareDns({_,wire,_,_->
            sent.incrementAndGet()
            if(time.get()<15000) throw IOException()
            dnsReply(wire,ttl=80)
        }, now=time::get)
        fun ok(name: String) = try { dns.lookup(name).isNotEmpty() } catch (_:UnknownHostException) { false }
        assertFalse(ok("blackout.example"))
        assertEquals(8,sent.get())
        time.set(14000)
        assertFalse(ok("held.example"))
        time.set(14999)
        assertFalse(ok("held.example"))
        assertEquals(8,sent.get())
        time.set(16000)
        val before=sent.get()
        val same=ok("held.example")
        val delta=sent.get()-before
        assertTrue(ok("fresh.example"))
        time.set(19000)
        assertTrue(ok("held.example"))
        println("t=16 same=$same sends=$delta t=19 total="+sent.get())
        assertTrue(same)
        assertEquals(2,delta)
        assertEquals(12,sent.get())
        dns.close()
    }

    @Test fun staggeredCooldownAndSingleFamilyKeepPartialAndActualFailuresBounded() {
        val time = AtomicLong()
        val sent = AtomicInteger()
        val dns = CloudflareDns({ endpoint, wire, _, _ ->
            sent.incrementAndGet()
            if (time.get() < 14000) {
                time.updateAndGet { maxOf(it, endpoint * 100L) }
                throw IOException()
            }
            dnsReply(wire, ttl=100)
        }, now=time::get)
        fun miss(name: String) = assertThrows(CloudflareDns.Unavailable::class.java) { dns.lookup(name) }
        miss("initial.example")
        time.set(14000)
        miss("waiting.example")
        time.set(14999)
        miss("waiting.example")
        assertEquals(8,sent.get())
        time.set(15000)
        assertTrue(dns.lookup("waiting.example").isNotEmpty())
        assertTrue(sent.get() in 9..10)
        dns.close()

        time.set(0)
        sent.set(0)
        val partial = CloudflareDns({_,wire,_,_ ->
            sent.incrementAndGet()
            if (dnsFamily(wire)==Type.AAAA && time.get() < 15000) throw IOException()
            dnsReply(wire,ttl=100)
        },now=time::get)
        assertEquals(1,partial.lookup("first.example").size)
        time.set(14000)
        assertEquals(1,partial.lookup("partial.example").size)
        time.set(16000)
        assertEquals(1,partial.lookup("partial.example").size)
        assertEquals(6,sent.get())
        time.set(19000)
        assertEquals(2,partial.lookup("partial.example").size)
        partial.close()
    }

    @Test fun probeIsIndependentAndEligibleBurstSharesOneFlight() {
        val time = AtomicLong()
        val sent = AtomicInteger()
        val gate = java.util.concurrent.CountDownLatch(1)
        val dns = CloudflareDns({_,wire,_,_ ->
            sent.incrementAndGet()
            if (time.get()==0L) throw IOException()
            if (time.get()>=15000L) gate.awaitDns()
            dnsReply(wire,ttl=100)
        }, now=time::get)
        assertThrows(UnknownHostException::class.java) { dns.lookup("initial.example") }
        time.set(14000)
        assertTrue(dns.probe().a.responded)
        repeat(20) { assertThrows(UnknownHostException::class.java) { dns.lookup("waiting.example") } }
        assertEquals(10,sent.get())
        time.set(15000)
        val burst = List(30) { dnsCaller { dns.lookup("waiting.example") } }
        try {
            waitForDns { dns.load().callers == 30 }
            assertEquals(1,dns.load().active)
        } finally { gate.countDown() }
        burst.forEach { assertEquals(2,it.dnsResult().size) }
        assertEquals(12,sent.get())
        dns.close()
    }

    @Test fun failedSendsAreNotSyntheticEvenForMalformedReplies() {
        for (transport in listOf(false,true)) {
            val time=AtomicLong()
            val sent=AtomicInteger()
            val dns=CloudflareDns({_,_,_,_ ->
                sent.incrementAndGet()
                if (transport) throw IOException()
                byteArrayOf(1)
            }, now=time::get)
            repeat(2) {
                assertThrows(UnknownHostException::class.java) { dns.lookup("broken.example") }
                time.set(4999)
            }
            assertEquals(8,sent.get())
            time.set(5000)
            assertThrows(UnknownHostException::class.java) { dns.lookup("broken.example") }
            assertEquals(if (transport) 8 else 16,sent.get())
            time.set(15000)
            assertThrows(UnknownHostException::class.java) { dns.lookup("broken.example") }
            assertEquals(if (transport) 16 else 24,sent.get())
            dns.close()
        }
    }

    @Test fun healthyAndSlowFamiliesAreParallelAndAnEmptyAnswerDoesNotStartGrace() {
        for ((delay,empty) in listOf(50L to false,800L to false,800L to true)) {
            val start=java.util.concurrent.CountDownLatch(2)
            val dns=CloudflareDns({_,wire,_,_ ->
                start.countDown()
                start.awaitDns()
                val a=dnsFamily(wire)==Type.A
                Thread.sleep(if(a) 40 else delay)
                dnsReply(wire,empty=a && empty)
            })
            val before=monotonicDnsMs()
            val result=dns.lookup(DNS_TEST_HOST)
            val elapsed=monotonicDnsMs()-before
            println("A=40 empty=$empty AAAA=$delay elapsed=$elapsed addresses="+result.size)
            assertEquals(if (delay==50L) 2 else 1,result.size)
            if (empty) assertTrue(elapsed>=750)
            else if (delay==800L) assertTrue(elapsed in 300..749)
            dns.close()
        }
    }

    @Test fun defaultQueueAndTotalDeadlines() {
        val started=java.util.concurrent.CountDownLatch(8)
        val gate=java.util.concurrent.CountDownLatch(1)
        val dns=CloudflareDns({_,wire,_,_ ->
            started.countDown()
            gate.await()
            dnsReply(wire)
        })
        val before=monotonicDnsMs()
        val held=List(4) { dnsCaller { dns.lookup("held$it.example") } }
        try {
            started.awaitDns()
            val queue=monotonicDnsMs()
            assertThrows(CloudflareDns.Busy::class.java) { dns.lookup(DNS_TEST_HOST) }
            val elapsed=monotonicDnsMs()-queue
            assertTrue(elapsed in 720..1600)
            for (task in held) {
                val error=assertThrows(java.util.concurrent.ExecutionException::class.java) {
                    task.get(10,java.util.concurrent.TimeUnit.SECONDS)
                }
                assertTrue(error.cause is CloudflareDns.Unavailable)
            }
            val total=monotonicDnsMs()-before
            println("queue=$elapsed total=$total")
            assertTrue(total in 7950..9500)
        } finally { gate.countDown(); dns.close() }
    }

}
