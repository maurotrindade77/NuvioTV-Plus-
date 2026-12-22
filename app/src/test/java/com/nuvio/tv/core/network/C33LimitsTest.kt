package com.nuvio.tv.core.network

import java.io.IOException
import java.net.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class C33LimitsTest {
    private val clock = AtomicLong(50)
    private val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
        .protectAddonRequests(AddonTraffic(PlaybackOriginCooldowns(clock::get), clock::get)).build()

    private fun call(server: MockWebServer, path: String = "/") =
        client.newCall(Request.Builder().url(server.url(path)).build())

    @Test fun preciseDeadlineAndNoExtensionFromLocalRejections() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "120"))
            server.enqueue(MockResponse())
            call(server).execute().use { assertEquals(429, it.code) }
            clock.addAndGet(119999)
            call(server, "/different").execute().use {
                assertEquals(429, it.code)
                assertEquals("1", it.header("Retry-After"))
            }
            assertEquals(1, server.requestCount)
            clock.incrementAndGet()
            call(server).execute().use { assertEquals(200, it.code) }
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun delayedRedirectDoesNotContactTarget() {
        MockWebServer().use { a ->
            MockWebServer().use { b ->
                b.enqueue(MockResponse())
                a.enqueue(MockResponse().setResponseCode(307).setHeader("Location", b.url("/"))
                    .setHeader("Retry-After", "90"))
                call(a).execute().use { assertEquals(503, it.code) }
                assertEquals(0, b.requestCount)
                call(b).execute().use { assertEquals(200, it.code) }
            }
        }
    }

    @Test fun redirectedRequestAlsoChecksDestinationCooldown() {
        MockWebServer().use { a ->
            MockWebServer().use { b ->
                b.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "3000000000"))
                b.enqueue(MockResponse())
                a.enqueue(MockResponse().setResponseCode(302).setHeader("Location", b.url("/other")))
                call(b).execute().use { assertEquals(503, it.code) }
                call(a).execute().use { assertEquals(503, it.code) }
                assertEquals(1, b.requestCount)
            }
        }
    }

    @Test fun fourthWaitsForHeadersThenFifthWaitsForWindowAndCanCancel() {
        val workers = Executors.newFixedThreadPool(5)
        val release = CountDownLatch(1)
        try {
            MockWebServer().use { server ->
                server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                    override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                        release.await(5, TimeUnit.SECONDS)
                        return MockResponse()
                    }
                }
                val batch = List(4) { workers.submit<Int> { call(server).execute().use { it.code } } }
                repeat(3) { checkNotNull(server.takeRequest(4, TimeUnit.SECONDS)) }
                assertEquals(null, server.takeRequest(200, TimeUnit.MILLISECONDS))
                release.countDown()
                batch.forEach { assertEquals(200, it.get(4, TimeUnit.SECONDS)) }
                assertEquals(4, server.requestCount)
                val queued = call(server)
                val result = workers.submit<Boolean> {
                    try { queued.execute().use { false } } catch (_: IOException) { true }
                }
                Thread.sleep(150)
                queued.cancel()
                assertTrue(result.get(4, TimeUnit.SECONDS))
                assertEquals(4, server.requestCount)
                clock.addAndGet(1000)
                call(server).execute().close()
                assertEquals(5, server.requestCount)
            }
        } finally {
            release.countDown()
            workers.shutdownNow()
        }
    }
}
