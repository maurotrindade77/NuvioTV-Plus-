package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker
import io.mockk.mockk
import java.net.SocketTimeoutException
import com.nuvio.tv.core.network.MediaConnectionPhase
import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import java.net.InetAddress
import java.nio.file.Files
import okhttp3.Cache
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class PlaybackAttemptHistoryTest {
    @Test fun `correlates only the same load exception and never stores private text`() {
        val secret = "https://fixture.invalid/a.m3u8?token=sensitive Authorization: Bearer xyz"
        val attempt = history.open(8, AttemptEngine.MEDIA3, AttemptDns.CLOUDFLARE, "test-session")
        val timeout = SocketTimeoutException(secret)
        val applied = TraceHlsPlaylist(1, 29, 7, 4)
        attempt.appliedPlaylist(applied)
        val point = TraceLivePoint(59_905L, 155L, 212L, applied)
        attempt.loadFault(now, TraceResource.SEGMENT, 71, timeout, point)
        val linked = attempt.playerFault(now, 2000, PlaybackException(secret, timeout, 2000), point)!!
        assertEquals(TraceCause.TIMEOUT, linked.cause)
        assertEquals(TraceResource.SEGMENT, linked.resource)
        assertEquals(71L, linked.loadId)
        val stuck = HlsPlaylistTracker.PlaylistStuckException(mockk<Uri>(relaxed = true))
        val unlinked = attempt.playerFault(now, 2000, PlaybackException(secret, stuck, 2000), point)!!
        assertEquals(TraceCause.PLAYLIST_STUCK, unlinked.cause)
        assertEquals(TraceResource.MANIFEST, unlinked.resource)
        assertNull(unlinked.loadId)
        attempt.loadFault(now, TraceResource.MANIFEST, 72, null)
        attempt.recovery(TraceRecoveryAction.WAITING, 2_000)
        val timeline = history.read(8).single()
        assertEquals("test-session", timeline.sessionId)
        assertEquals(applied, timeline.lastAppliedPlaylist)
        assertTrue(timeline.events.any { it.kind == AttemptEvent.LOAD_CANCELED && it.failure?.loadId == 72L })
        assertTrue(timeline.events.any { it.recovery == TraceRecoveryAction.WAITING && it.value == 2_000L })
        assertTrue(timeline.events.any { it.livePoint == point })
        assertFalse(timeline.toString().contains("fixture.invalid"))
        assertFalse(timeline.toString().contains("sensitive"))
        assertFalse(timeline.toString().contains("Authorization"))
    }
    private var now = 10_000L
    private val history = PlaybackAttemptHistory { now }

    @Test fun `retains frame and terminal error after a burst and ignores late events`() {
        val attempt = history.open(1, AttemptEngine.MEDIA3, AttemptDns.CLOUDFLARE)
        attempt.network(MediaConnectionPhase.HEADERS, 307)
        now += 30
        attempt.network(MediaConnectionPhase.HEADERS, 200)
        attempt.event(AttemptEvent.FIRST_FRAME)
        repeat(90) {
            now += 10
            attempt.event(AttemptEvent.BUFFERING)
            attempt.event(AttemptEvent.PLAYING)
        }
        attempt.event(AttemptEvent.PLAYER_ERROR, 2004)
        attempt.close(terminal = true)
        val before = history.read(1).single()
        now += 10
        attempt.close(terminal = true, code = 404)
        attempt.network(MediaConnectionPhase.HEADERS, 404)
        attempt.event(AttemptEvent.AUDIO_CLOCK)

        assertEquals(40, before.events.size)
        assertEquals(307L, before.events.single { it.kind == AttemptEvent.FIRST_RESPONSE }.value)
        assertEquals(2004L, before.events.single { it.kind == AttemptEvent.TERMINAL }.value)
        assertEquals(30L, before.events.single { it.kind == AttemptEvent.FIRST_FRAME }.atMs)
        assertEquals(before, history.read(1).single())
    }

    @Test fun `three per profile expire from close and actions do not start media`() {
        repeat(4) {
            val attempt = history.open(1, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
            attempt.event(AttemptEvent.RELOAD_SOURCES)
            attempt.event(AttemptEvent.CONFIRM_SOURCE)
            attempt.close()
        }
        history.open(2, AttemptEngine.MPV, AttemptDns.UNOBSERVED).event(AttemptEvent.MPV_START)
        assertEquals(listOf(4L, 3L, 2L), history.read(1).map { it.id })
        assertEquals(listOf(AttemptEvent.OPEN, AttemptEvent.RELOAD_SOURCES, AttemptEvent.CONFIRM_SOURCE, AttemptEvent.CLOSED),
            history.read(1).first().events.map { it.kind })
        assertEquals(AttemptEngine.MPV, history.read(2).single().engine)
        assertTrue(history.read(3).isEmpty())
        now += PlaybackAttemptHistory.TTL_MS - 1
        assertEquals(3, history.read(1).size)
        now++
        assertTrue(history.read(1).isEmpty())
        assertEquals(1, history.read(2).size)
    }

    @Test fun `the scoped media client records redirects and binds each call to its original attempt`() {
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val entry = server.url("/start?token=synthetic")
            server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", "/media"))
            server.enqueue(MockResponse().setBody("test media"))
            server.enqueue(MockResponse().setResponseCode(404))
            server.enqueue(MockResponse().setResponseCode(503))
            var current = history.open(1, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
            val client = PlayerPlaybackNetworking.createHttpClient(
                sourceUrl = entry.toString(),
                httpAccess = MediaHttpAccess(MediaHttpPermit(), connectionTrace = { current }),
            )
            val request = Request.Builder().url(entry).build()
            client.newCall(request).execute().use { assertEquals("test media", it.body?.string()) }
            val first = history.read(1).single()
            assertEquals(listOf(307L, 200L), first.events.filter { it.kind in setOf(AttemptEvent.FIRST_RESPONSE, AttemptEvent.HTTP_RESPONSE) }.map { it.value })
            assertTrue(first.events.none { it.kind == AttemptEvent.TLS_START || it.kind == AttemptEvent.TLS_END })
            assertFalse(first.toString().contains("synthetic"))

            val oldCall = client.newCall(request)
            current.close()
            current = history.open(1, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
            oldCall.execute().use { assertEquals(404, it.code) }
            client.newCall(request).execute().use { assertEquals(503, it.code) }
            current.close(terminal = true, code = 2004)
            val last = history.read(1).first()
            assertEquals(503L, last.events.single { it.kind == AttemptEvent.FIRST_RESPONSE }.value)
            assertTrue(last.events.none { it.kind == AttemptEvent.FIRST_FRAME || it.kind == AttemptEvent.CONNECT })
            assertEquals(4, server.requestCount)
        }
    }

    @Test fun `HTTP2 fallback reports the real second response under the parent attempt`() {
        val tls = PlaybackRedirectTest.TlsFixture()
        tls.server().use { server ->
            val url = server.url("/stream").newBuilder().host("127.0.0.1").build()
            server.enqueue(MockResponse().setResponseCode(403))
            server.enqueue(MockResponse().setResponseCode(502))
            val attempt = history.open(1, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
            val client = PlayerPlaybackNetworking.createHttpClient(
                defaultHeaders = mapOf("Referer" to "https://fixture.invalid/"),
                sourceUrl = url.toString(),
                baseClient = tls.client(),
                httpAccess = MediaHttpAccess(MediaHttpPermit(), connectionTrace = { attempt }),
            )
            client.newCall(Request.Builder().url(url).build()).execute().use { assertEquals(403, it.code) }
            val events = history.read(1).single().events
            assertEquals(403L, events.single { it.kind == AttemptEvent.FIRST_RESPONSE }.value)
            assertEquals(502L, events.single { it.kind == AttemptEvent.HTTP_RESPONSE }.value)
            assertTrue(events.any { it.kind == AttemptEvent.TLS_START })
            assertTrue(events.any { it.kind == AttemptEvent.TLS_END })
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun `a cached response does not invent network milestones`() {
        val cacheDir = Files.createTempDirectory("playback-attempt-cache").toFile()
        try {
            Cache(cacheDir, 1_024L * 1_024).use { cache ->
                MockWebServer().use { server ->
                    server.enqueue(MockResponse().setHeader("Cache-Control", "max-age=60").setBody("fixture"))
                    val url = server.url("/cache")
                    var attempt = history.open(4, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
                    val client = PlayerPlaybackNetworking.createHttpClient(
                        sourceUrl = url.toString(),
                        baseClient = PlayerPlaybackNetworking.playbackHttpClient.newBuilder().cache(cache).build(),
                        httpAccess = MediaHttpAccess(MediaHttpPermit(), connectionTrace = { attempt }),
                    )
                    val request = Request.Builder().url(url).build()
                    client.newCall(request).execute().use { assertEquals("fixture", it.body?.string()) }
                    attempt.close()
                    attempt = history.open(4, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
                    client.newCall(request).execute().use {
                        assertNotNull(it.cacheResponse)
                        assertEquals("fixture", it.body?.string())
                    }
                    assertEquals(listOf(AttemptEvent.OPEN), history.read(4).first().events.map { it.kind })
                    assertEquals(1, server.requestCount)
                }
            }
        } finally {
            cacheDir.deleteRecursively()
        }
    }
}
