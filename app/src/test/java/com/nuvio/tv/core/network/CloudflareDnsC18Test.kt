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

}
