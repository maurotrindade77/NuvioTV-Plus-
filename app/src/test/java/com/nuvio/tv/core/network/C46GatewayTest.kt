package com.nuvio.tv.core.network

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class C46GatewayTest {
    @Test fun retryAfterOnGatewayAppliesOnlyToTheSameGet() {
        var now = 10L
        val client = OkHttpClient.Builder().protectAddonRequests(
            AddonTraffic(PlaybackOriginCooldowns({ now }, { 0L }), { now })
        ).build()
        MockWebServer().use { server ->
            fun get(path: String) = client.newCall(Request.Builder().url(server.url(path)).build())
                .execute().use { it.code }
            server.enqueue(MockResponse().setResponseCode(502).setHeader("Retry-After", "30"))
            server.enqueue(MockResponse().setBody("other"))
            server.enqueue(MockResponse().setBody("ready"))
            assertEquals(502, get("/manifest.json?p=A"))
            assertEquals(502, get("/manifest.json?p=A"))
            assertEquals(200, get("/manifest.json?p=a"))
            assertEquals(2, server.requestCount)
            now += 30_000L
            assertEquals(200, get("/manifest.json?p=A"))
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun noInventedDelayOrAutomaticReplayForUnqualified502() {
        val client = OkHttpClient.Builder().protectAddonRequests(AddonTraffic(
            PlaybackOriginCooldowns({ 0L }, { 0L }))).build()
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(502))
            server.enqueue(MockResponse().setBody("next"))
            val request = Request.Builder().url(server.url("/manifest.json")).build()
            assertEquals(502, client.newCall(request).execute().use { it.code })
            assertEquals(1, server.requestCount)
            assertEquals(200, client.newCall(request).execute().use { it.code })
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun localWaitAndRevalidationAreDistinguishedWithoutAddingHeaders() {
        val client = OkHttpClient.Builder().protectAddonRequests(AddonTraffic(
            PlaybackOriginCooldowns({ 0L }, { 0L }))).build()
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(502).setHeader("Retry-After", "15"))
            fun measured(): ManifestDispatch {
                val tag = ManifestDispatch()
                client.newCall(Request.Builder().url(server.url("/manifest.json?fixture=1"))
                    .header("If-None-Match", "fixture").tag(ManifestDispatch::class.java, tag).build())
                    .execute().use { assertEquals(502, it.code) }
                return tag
            }
            val sent = measured()
            val paused = measured()
            assertEquals(1, sent.exchanges)
            assertTrue(sent.conditional)
            assertFalse(sent.paused)
            assertEquals(0, paused.exchanges)
            assertTrue(paused.paused)
            assertEquals(1, server.requestCount)
            assertFalse(server.takeRequest().headers.toString().contains("ManifestDispatch"))
        }
    }
}
