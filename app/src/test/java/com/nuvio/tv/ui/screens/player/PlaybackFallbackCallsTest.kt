package com.nuvio.tv.ui.screens.player

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLException
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Test

class PlaybackFallbackCallsTest {
    private fun response(req: Request, code: Int, text: String) = Response.Builder()
        .request(req).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
        .body(text.toResponseBody()).build()

    @Test fun retryKeepsOriginalErrorOrLearnsSuccessfulHost() {
        for (status in listOf(200, 403, 500, -1)) {
            val primaries = AtomicInteger()
            val retries = AtomicInteger()
            val child = OkHttpClient.Builder().addInterceptor {
                retries.incrementAndGet()
                assertEquals("bytes=100-", it.request().header("Range"))
                if (status == -1) throw IOException("fixture")
                response(it.request(), status, "retry")
            }.build()
            val client = OkHttpClient.Builder().eventListenerFactory(PlaybackConnectionEvents)
                .addInterceptor(PlayerPlaybackNetworking.Http2On403Interceptor(child))
                .addInterceptor { primaries.incrementAndGet(); response(it.request(), 403, "original") }.build()
            val req = Request.Builder().url("https://status${status}.invalid/item").header("Range", "bytes=100-").build()
            repeat(2) {
                client.newCall(req).execute().use {
                    assertEquals(if (status == 200) 200 else 403, it.code)
                    assertEquals(if (status == 200) "retry" else "original", it.body!!.string())
                }
            }
            assertEquals(2, retries.get())
            assertEquals(if (status == 200) 1 else 2, primaries.get())
        }
    }

    @Test fun cancellationAfterHeadersInterruptsTheDeliveredFallbackBody() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("x".repeat(8192)).throttleBody(1, 250, TimeUnit.MILLISECONDS))
            server.start()
            val stopped = CountDownLatch(1)
            val child = OkHttpClient.Builder().eventListener(object : okhttp3.EventListener() {
                override fun canceled(call: Call) { stopped.countDown() }
            }).addInterceptor { it.proceed(it.request().newBuilder().url(server.url("/body")).build()) }.build()
            val client = OkHttpClient.Builder().eventListenerFactory(PlaybackConnectionEvents)
                .addInterceptor(PlayerPlaybackNetworking.Http2On403Interceptor(child))
                .addInterceptor { response(it.request(), 403, "original") }.build()
            val parent = client.newCall(Request.Builder().url("https://slow-body.invalid/item").build())
            parent.execute().use { reply ->
                assertEquals(200, reply.code)
                val source = reply.body!!.source()
                assertEquals('x'.code.toByte(), source.readByte())
                parent.cancel()
                assertTrue(stopped.await(3, TimeUnit.SECONDS))
                try {
                    source.readByteArray()
                    fail("Canceled body unexpectedly completed")
                } catch (_: IOException) {
                    assertTrue(parent.isCanceled())
                }
            }
        }
    }

    @Test fun cancelOrDeadlineStopsBlockedChildTransport() {
        for (tls in listOf(false, true)) for (timeout in listOf(false, true)) {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
                server.start()
                val ended = CountDownLatch(1)
                val child = OkHttpClient.Builder().eventListener(object : okhttp3.EventListener() {
                    override fun callFailed(call: Call, ioe: IOException) { ended.countDown() }
                }).addInterceptor { it.proceed(it.request().newBuilder().url(server.url("/fixture")).build()) }.build()
                val builder = OkHttpClient.Builder().eventListenerFactory(PlaybackConnectionEvents)
                if (timeout) builder.callTimeout(2, TimeUnit.SECONDS)
                if (tls) builder.addInterceptor(PlayerPlaybackNetworking.tlsFallback { child })
                    .addInterceptor { throw SSLException("fixture") }
                else builder.addInterceptor(PlayerPlaybackNetworking.Http2On403Interceptor(child))
                    .addInterceptor { response(it.request(), 403, "original") }
                val parent = builder.build().newCall(Request.Builder().url("https://blocked.invalid/item").build())
                val worker = Executors.newSingleThreadExecutor()
                try {
                    val result = worker.submit<Boolean> {
                        try { parent.execute().use {}; false } catch (_: IOException) { true }
                    }
                    assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
                    if (!timeout) parent.cancel()
                    assertTrue(result.get(5, TimeUnit.SECONDS))
                    assertTrue(ended.await(3, TimeUnit.SECONDS))
                } finally { parent.cancel(); worker.shutdownNow() }
            }
        }
    }
}
