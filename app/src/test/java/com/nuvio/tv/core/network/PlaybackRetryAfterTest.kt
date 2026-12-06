package com.nuvio.tv.core.network

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackRetryAfterTest {
    @Test fun waitsForTheActualRedirectOriginAcrossClientsAndLeavesOtherOriginsAvailable() {
        var elapsed = 0L
        val cooldowns = PlaybackOriginCooldowns({ elapsed }, { 0L })
        MockWebServer().use { entry ->
            MockWebServer().use { cdn ->
                fun client() = OkHttpClient.Builder().followPlaybackRedirects(cooldowns = cooldowns).build()
                val media = Request.Builder().url(entry.url("/manifest")).build()
                val segment = Request.Builder().url(cdn.url("/segment")).build()
                entry.enqueue(MockResponse().setResponseCode(307).setHeader("Location", segment.url.toString()))
                cdn.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "Thu, 1 Jan 1970 00:02:00 GMT"))
                client().newCall(media).execute().use { assertEquals(503, it.code) }
                assertEquals(1, cdn.requestCount)

                elapsed = 119_999L
                client().newCall(segment).execute().use {
                    assertEquals(503, it.code)
                    assertEquals("1", it.header("Retry-After"))
                }
                assertEquals(1, cdn.requestCount)
                entry.enqueue(MockResponse().setBody("independent"))
                client().newCall(media).execute().use { assertEquals("independent", it.body!!.string()) }

                elapsed = 120_000L
                cdn.enqueue(MockResponse().setResponseCode(206).setBody("media"))
                client().newCall(segment).execute().use { assertEquals("media", it.body!!.string()) }
                assertEquals(2, cdn.requestCount)
            }
        }
    }
}
