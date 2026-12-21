package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import java.net.InetAddress
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class C29PlaybackTest {
    private val fixture = PlaybackRedirectTest()
    private val source = MockWebServer()
    private val cdn = MockWebServer()
    private val ref = "https://example.org/"
    private val trace = PlaybackAttemptHistory { 10L }.open(1, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
    private val access = MediaHttpAccess(MediaHttpPermit(), resource = "HLS", connectionTrace = { trace })

    @Before fun setup() {
        fixture.installUriFixture()
        for (server in listOf(source, cdn)) server.start(InetAddress.getByName("127.0.0.1"), 0)
    }

    @After fun close() {
        cdn.shutdown()
        source.shutdown()
        fixture.removeUriFixture()
    }

    private fun read(
        referer: String?, redirect: Boolean, context: MediaHttpAccess = access,
        code: Int? = 200, other: Map<String, String> = emptyMap(),
    ): Int {
        val target = cdn.url("/segment.ts")
        val headers = mutableMapOf("Authorization" to "Bearer private", "Cookie" to "id=private",
            "Origin" to "https://private.invalid", "X-Custom" to "private", "Accept-Language" to "pt-BR")
        if (referer != null) headers["rEfErEr"] = referer
        headers.putAll(other)
        if (redirect) source.enqueue(MockResponse().setResponseCode(307).setHeader("Location", target))
        if (code != null) cdn.enqueue(MockResponse().setResponseCode(code).setBody("test"))
        val loader = PlayerPlaybackNetworking.createHttpDataSourceFactory(
            headers, sourceUrl = source.url("/index.m3u8").toString(), httpAccess = context,
        ).createDataSource()
        val url = if (redirect) source.url("/start") else target
        return try {
            loader.open(DataSpec.Builder().setUri(Uri.parse(url.toString())).build())
            assertEquals(4, loader.read(ByteArray(16), 0, 16))
            200
        } catch (e: InvalidResponseCodeException) {
            e.responseCode
        } finally {
            loader.close()
            if (redirect) {
                val original = source.takeRequest()
                assertEquals("Bearer private", original.getHeader("Authorization"))
                if (other.isEmpty()) assertEquals(referer, original.getHeader("Referer"))
            }
        }
    }

    @Test fun publicSiteSurvivesDirectAndRedirectedHlsRequests() {
        for (redirect in listOf(false,true)) {
            assertEquals(200, read(ref, redirect))
            val request = cdn.takeRequest()
            assertEquals(ref, request.getHeader("Referer"))
            assertEquals("pt-BR", request.getHeader("Accept-Language"))
            for (key in listOf("Authorization", "Cookie", "Origin", "X-Custom")) assertNull(request.getHeader(key))
        }
        assertEquals(1, source.requestCount)
        assertEquals(2, cdn.requestCount)
    }

    @Test fun privateAndAmbiguousValuesStayOnOriginalServer() {
        for (value in listOf(null, ref+"private", ref+"?id=private", ref+"#private", "https://user:pass@example.org/",
            "https://127.0.0.1/", "http://example.org/", "https://example.org:8443/", "https://localhost/", "https://site.invalid/", "https://example.local/",
            "https://example.org/private/../", "https://secret.example.org/")) {
            read(value, true)
            assertNull(cdn.takeRequest().getHeader("Referer"))
        }
        read(ref, false, other = mapOf("Referer" to "https://second.invalid/"))
        assertNull(cdn.takeRequest().getHeader("Referer"))
        read(ref, false, access.copy(resource = "DASH"))
        assertNull(cdn.takeRequest().getHeader("Referer"))
        read(ref, true, MediaHttpAccess(resource = "HLS"))
        assertNull(cdn.takeRequest().getHeader("Referer"))
    }

    @Test fun logRecordsOnlyTheDecisionAndBindsItToTheOriginalAttempt() {
        assertEquals(404, read(ref + "private?key=secret", true, code = 404))
        val first = trace.snapshot(10).logAttempt(0)
        assertEquals("Último 404 HLS +0 ms · outra origem · saltos 1 · Referer retido", first.lastHlsMiss)
        assertEquals(1, first.misses)
        assertEquals(1, first.redirects)
        assertEquals(404, read(ref, false, code = 404))
        val last = trace.snapshot(10).logAttempt(0)
        assertEquals("Último 404 HLS +0 ms · outra origem · saltos 0 · Referer enviado", last.lastHlsMiss)
        trace.close()
        read(null, true, code = 404)
        assertEquals(last.lastHlsMiss, trace.snapshot(10).lastHlsMiss)
    }

    @Test fun serverRequiresPublicSiteAndRejectsUnqualifiedRequestsWithoutExtraGets() {
        cdn.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse =
                if (request.getHeader("Referer") == ref) MockResponse().setBody("test")
                else MockResponse().setResponseCode(404).setHeader("Cache-Control", "no-store")
        }
        for (redirect in listOf(false, true)) {
            assertEquals(404, read(null, redirect, code = null))
            assertEquals(404, read(ref + "?token=private", redirect, code = null))
            assertEquals(200, read(ref, redirect, code = null))
        }
        assertEquals(3, source.requestCount)
        assertEquals(6, cdn.requestCount)
    }

    @Test fun tlsOriginMayShareOnlyTheSiteWithTlsAndNeverOnADowngrade() {
        val tls = PlaybackRedirectTest.TlsFixture()
        tls.server().use { secure ->
            tls.server().use { target ->
                val client = PlayerPlaybackNetworking.createHttpClient(
                    mapOf("Referer" to ref, "Authorization" to "private", "Cookie" to "private"),
                    sourceUrl = secure.url("/main.m3u8").newBuilder().host("127.0.0.1").build().toString(), baseClient = tls.client(), httpAccess = access,
                )
                for (server in listOf(target, cdn)) {
                    server.enqueue(MockResponse().setBody("segment"))
                    secure.enqueue(MockResponse().setResponseCode(307).setHeader("Location", server.url("/segment").newBuilder().host("127.0.0.1").build()))
                    client.newCall(okhttp3.Request.Builder().url(secure.url("/start").newBuilder().host("127.0.0.1").build()).build()).execute().use {
                        assertEquals("segment", it.body.string())
                    }
                    val request = server.takeRequest()
                    assertEquals(if (server === target) ref else null, request.getHeader("Referer"))
                    assertNull(request.getHeader("Authorization"))
                    assertNull(request.getHeader("Cookie"))
                }
            }
        }
    }

    @Test fun extraPreparesOnlyCoverTwoLiveSegmentRetriesOnUnchangedTransport() {
        val f = PlaybackRecoveryFailure("error", RejectedMediaResource.SEGMENT, 404, true, false, true)
        for (i in 1..6) assertEquals(i in 2..3, f.canRetryLiveSegment(i, true, true, null))
        assertFalse(f.canRetryLiveSegment(2, false, true, null))
        assertFalse(f.canRetryLiveSegment(2, true, false, null))
        assertFalse(f.canRetryLiveSegment(2, true, true, 100))
        for (other in listOf(f.copy(status = 429), f.copy(status = 503), f.copy(liveWindow = true),
            f.copy(canReopen = false), f.copy(stalledAtPosition = 500), f.copy(renewBeforeReopening = true),
            f.copy(resource = RejectedMediaResource.KEY), f.copy(resource = RejectedMediaResource.MANIFEST))) {
            assertFalse(other.canRetryLiveSegment(2, true, true, null))
        }
    }

    private fun playlist(name: String, count: Int, duration: Int): HlsMediaPlaylist {
        val body = buildString {
            append("#EXTM3U\n#EXT-X-TARGETDURATION:$duration\n")
            repeat(count) { append("#EXTINF:$duration,\n$name-$it.ts\n") }
        }
        return HlsPlaylistParser().parse(Uri.parse(source.url("/live.m3u8").toString()),body.byteInputStream()) as HlsMediaPlaylist
    }

    private fun transfer(from: HlsMediaPlaylist, position: Long, following: Boolean, deliberate: Boolean): HlsSourceHandoff =
        HlsSourceHandoff::class.java.declaredConstructors.single { it.parameterCount == 5 }.apply {
            isAccessible = true
        }.newInstance(position,from,following,deliberate,null) as HlsSourceHandoff

    @Test fun unrelatedEqualWindowsDoNotForceAnUnverifiedSeekAtLiveEdge() {
        val from = playlist("a",20,3)
        assertNull(transfer(from,51000,true,false).destination(51000, playlist("b",4,15)))
    }

    @Test fun reverseSwitchKeepsRepresentableDelayAndNeverSeeksBeyondWindow() {
        val from = playlist("a",10,15)
        val to = playlist("b",20,3)
        assertEquals(21000L, transfer(from,111000,false,true).destination(111000, to))
        assertNull(transfer(from,70000,false,true).destination(70000, to))
        assertEquals(5000L, transfer(from,111000,false,true).destination(5000, to))
    }
}
