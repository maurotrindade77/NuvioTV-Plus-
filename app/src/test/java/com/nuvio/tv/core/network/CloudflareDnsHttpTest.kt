package com.nuvio.tv.core.network

import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.xbill.DNS.Message
import org.xbill.DNS.Type

class CloudflareDnsHttpTest {
    @get:Rule val dnsClock = DnsElapsedClockRule()

    @Test fun partialReturnCancelsTheActualOkhttpCallWithoutAffectingOtherNamesOrRouteHealth() {
        val slowHeaders = CountDownLatch(1)
        val slowFailed = CountDownLatch(1)
        val independentStarted = CountDownLatch(2)
        val independentRelease = CountDownLatch(1)
        val canceled = ConcurrentLinkedQueue<String>()
        val triedRoutes = ConcurrentLinkedQueue<Pair<String, Int>>()
        val client = OkHttpClient.Builder().retryOnConnectionFailure(false)
            .eventListener(object : EventListener() {
                override fun responseHeadersEnd(call: Call, response: Response) {
                    if (call.request().url.encodedPath == "/slow") slowHeaders.countDown()
                }

                override fun canceled(call: Call) {
                    assertTrue(call.isCanceled())
                    canceled += call.request().url.encodedPath
                }

                override fun callFailed(call: Call, ioe: IOException) {
                    if (call.request().url.encodedPath == "/slow") slowFailed.countDown()
                }
            }).build()

        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val query = request.body.readByteArray()
                    val response = MockResponse().setHeader("Content-Type", "application/dns-message")
                        .setBody(Buffer().write(dnsReply(query)))
                    when (request.path) {
                        "/independent" -> {
                            independentStarted.countDown()
                            independentRelease.awaitDns()
                        }
                        "/slow" -> response.setBodyDelay(2500, TimeUnit.MILLISECONDS)
                        "/fast" -> slowHeaders.awaitDns()
                    }
                    return response
                }
            }
            val dns = CloudflareDns({ route, wire, timeout, cancellation ->
                val query = Message(wire).question
                val path = when (query.name.toString()) {
                    "$DNS_TEST_HOST." -> if (query.type == Type.AAAA) "slow" else "fast"
                    "independent.example." -> "independent"
                    else -> "fresh"
                }
                triedRoutes += path to route
                CloudflareDohTransport.executeDoh(client, server.url("/$path").toString(), wire, timeout, cancellation).wire
            })
            try {
                val independent = dnsCaller { dns.lookup("independent.example") }
                independentStarted.awaitDns()
                val result = dns.lookup(DNS_TEST_HOST)
                assertEquals(4, result.single().address.size)
                assertEquals(listOf("/slow"), canceled.toList())
                slowFailed.awaitDns()
                independentRelease.countDown()
                assertEquals(2, independent.dnsResult().size)
                assertEquals(2, dns.lookup("fresh.example").size)
                assertEquals(listOf(0, 0), triedRoutes.filter { it.first == "fresh" }.map { it.second })
            } finally {
                independentRelease.countDown()
                dns.close()
                client.connectionPool.evictAll()
            }
        }
    }

    @Test fun invalidationAndTheGlobalDeadlineBothAbortTheActualHttpCalls() {
        for (invalidate in listOf(false, true)) {
            val headers = CountDownLatch(2)
            val transportFailed = CountDownLatch(2)
            val canceled = ConcurrentLinkedQueue<Call>()
            val client = OkHttpClient.Builder().retryOnConnectionFailure(false)
                .eventListener(object : EventListener() {
                    override fun responseHeadersEnd(call: Call, response: Response) = headers.countDown()
                    override fun canceled(call: Call) {
                        canceled += call
                    }
                    override fun callFailed(call: Call, ioe: IOException) = transportFailed.countDown()
                }).build()
            MockWebServer().use { server ->
                repeat(2) {
                    server.enqueue(MockResponse().setHeader("Content-Type", "application/dns-message")
                        .setBody("unread response").setBodyDelay(2, TimeUnit.SECONDS))
                }
                val dns = CloudflareDns({ _, wire, timeout, cancellation ->
                    CloudflareDohTransport.executeDoh(client, server.url("/dns-query").toString(), wire, timeout, cancellation).wire
                })
                try {
                    val lookup = dnsCaller { dns.lookup(DNS_TEST_HOST, monotonicDnsMs() + 700) }
                    headers.awaitDns()
                    if (invalidate) dns.close()
                    val failure = lookup.dnsFailure()
                    assertTrue(if (invalidate) failure is CloudflareDns.GenerationLost else failure is CloudflareDns.Unavailable)
                    transportFailed.awaitDns()
                    assertEquals(2, canceled.size)
                    assertTrue(canceled.all { it.isCanceled() })
                    assertEquals(2, server.requestCount)
                } finally {
                    dns.close()
                    client.connectionPool.evictAll()
                }
            }
        }
    }
}
