package com.nuvio.tv.ui.screens.player

import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import io.mockk.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import okhttp3.Request
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class C31PlaybackTest {
    private val site = "https://example.org"

    @Test fun explicitPublicOriginFollowsOnlyVerifiedTlsRoute() {
        val tls = PlaybackRedirectTest.TlsFixture()
        tls.server().use { source -> tls.server().use { target -> tls.server().use { third ->
            fun url(server: MockWebServer) = server.url("/live.ts").newBuilder().host("127.0.0.1").build()
            val headers = mapOf("Origin" to site, "Referer" to "$site/", "Authorization" to "private",
                "X-Session" to "private", "Cookie" to "private")
            val access = MediaHttpAccess(MediaHttpPermit(),resource = "HLS")
            fun request(redirects: Int, fields: Map<String,String> = headers): String? {
                val client = PlayerPlaybackNetworking.createHttpClient(fields,sourceUrl = url(source).toString(),
                    baseClient = tls.client(), httpAccess = access)
                if (redirects > 0) source.enqueue(MockResponse().setResponseCode(307).setHeader("Location",url(target)))
                if (redirects == 2) target.enqueue(MockResponse().setResponseCode(307).setHeader("Location",url(third)))
                val last = if (redirects == 2) third else target
                last.enqueue(MockResponse().setBody("ok"))
                val req = Request.Builder().url(url(if (redirects > 0) source else target)).build()
                client.newCall(req).execute().use { assertEquals("ok", it.body.string()) }
                if (redirects > 0) source.takeRequest()
                if (redirects == 2) target.takeRequest()
                val final = last.takeRequest()
                for (name in listOf("Cookie","Authorization","X-Session")) assertNull(final.getHeader(name))
                return final.getHeader("Origin")
            }
            assertNull(request(0))
            assertNull(request(2))
            for (bad in listOf("null","$site/path","$site?key=x","https://user@example.org",
                "http://example.org","https://id.example.org","https://127.0.0.1")) {
                assertNull(request(1,mapOf("Origin" to bad)))
            }
            assertNull(request(1,headers + ("origin" to "https://second.org")))
            assertEquals(site,request(1))
        }}}
    }

    @Test fun invalidHeadersCannotReachTheDispatcher() {
        val clean = PlayerMediaSourceFactory.sanitizeHeaders(mapOf(
            "Referer" to "$site/ação", "X-Extra" to "ação", "X Bad" to "bad", "X-Split" to "x\r\ny",
            "Accept" to "video/*", "User-Agent" to "My Player", "Range" to "bytes=5-"
        ))
        assertEquals(mapOf("Referer" to "$site/a%C3%A7%C3%A3o", "Accept" to "video/*","User-Agent" to "My Player"),clean)
    }

    private fun DataSource.load(url: String, start: Long = 0): ByteArray {
        try {
            open(DataSpec.Builder().setUri(Uri.parse(url)).setPosition(start).build())
            val out = java.io.ByteArrayOutputStream()
            val block = ByteArray(97)
            while (true) {
                val n = read(block,0,block.size)
                if (n < 0) break
                out.write(block,0,n)
            }
            return out.toByteArray()
        } finally { close() }
    }

    @Test fun oneUseVodSegmentsSurviveWithoutRangeProbe() {
        val fixture = PlaybackRedirectTest()
        fixture.installUriFixture()
        try {
            MockWebServer().use { server ->
                val chunk = checkNotNull(javaClass.getResourceAsStream("/playback-redirect-segment.ts")).use { it.readBytes() }
                val playlist = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\na.ts\n#EXTINF:4,\nb.ts\n#EXT-X-ENDLIST\n"
                val seen = mutableSetOf<String>()
                server.dispatcher = object: Dispatcher() {
                    @Synchronized override fun dispatch(request: RecordedRequest): MockResponse {
                        val path = request.path!!
                        if (!seen.add(path)) return MockResponse().setResponseCode(404)
                        return if(path.endsWith("m3u8")) MockResponse().setBody(playlist)
                            else MockResponse().setBody(Buffer().write(chunk))
                    }
                }
                val entry = server.url("/vod.m3u8").toString()
                val f = HlsParameterSetInitDataSource.Factory(PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl=entry))
                assertArrayEquals(playlist.toByteArray(),f.createDataSource().load(entry))
                assertEquals(1,server.requestCount)
                for (name in listOf("a.ts","b.ts")) assertArrayEquals(chunk,f.createDataSource().load(server.url("/$name").toString()))
                assertEquals(3,server.requestCount)
            }
        } finally { fixture.removeUriFixture() }
    }

    @Test fun liveRefillDuringRecoveryWaitKeepsThePlayer() = runTest {
        mockkStatic(SystemClock::class)
        try {
            every { SystemClock.elapsedRealtime() } answers { testScheduler.currentTime }
            PlaybackSourceRenewalControllerTest().withMocks {
                val h = PlaybackSourceRenewalControllerTest.Harness(this)
                val c = h.controller
                val p = mockk<ExoPlayer>(relaxed=true)
                every { c._exoPlayer } returns p
                every { p.playbackState } returns Player.STATE_BUFFERING
                every { p.playerError } returns null
                every { p.isCurrentMediaItemLive } returns true
                every { p.playWhenReady } returns true
                every { c.pendingPreviewSeekPosition } returns null
                every { p.currentPosition } returns 4000L
                var ahead = 0L
                every { p.bufferedPosition } answers { 4000L + ahead }
                every { p.totalBufferedDuration } answers { ahead }
                try {
                    assertTrue(c.handleStalledPlayback(4000,true))
                    runCurrent()
                    advanceTimeBy(1500)
                    ahead = 2000
                    advanceTimeBy(500)
                    runCurrent()
                    verify(exactly=0) { p.stop() }
                    verify(exactly=0) { p.prepare() }
                    assertNull(c.playbackRecovery)
                } finally { c.cancelPlaybackSourceRenewal(); c.cancelStallWatchdog() }
            }
        } finally { unmockkStatic(SystemClock::class) }
    }

    @Test fun rangeIdentityRequiresExactBytesDurationAndPlaybackMargin() {
        val fixture = PlaybackRedirectTest()
        fixture.installUriFixture()
        try {
            fun list(start: Int, n: Int, group: Int, name: String = "file.ts", seconds: Int = 3,
                     prefix: String = "", shift: Int = 0): androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist {
                val body = buildString {
                    append("#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXT-X-MEDIA-SEQUENCE:10\n")
                    append(prefix)
                    repeat(n) {
                        append("#EXTINF:" + seconds*group + ",\n#EXT-X-BYTERANGE:" + 1880*group + "@" +
                            ((start + it*group)*1880+shift) + "\n$name\n")
                    }
                }
                return androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser().parse(
                    Uri.parse("$site/media.m3u8"),body.byteInputStream()) as androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
            }
            val old = list(14,20,1)
            fun at(dest: androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist) =
                HlsSourceHandoff.sharedPosition(old,dest,13001)
            assertEquals(55001L,at(list(0,18,2)))
            assertNull(at(list(0,18,2,shift=188)))
            assertNull(at(list(0,18,2,seconds=2)))
            assertNull(at(list(0,18,2,name="other.ts")))
            assertNull(at(list(0,18,2,prefix="#EXT-X-DISCONTINUITY\n")))
            assertNull(at(list(0,18,2,prefix="#EXT-X-KEY:METHOD=AES-128,URI=\"key\"\n")))
            assertNull(at(list(0,10,2)))
        } finally { fixture.removeUriFixture() }
    }

    @Test fun headerAndRangeDiagnosticsNeverPersistPrivateData() {
        val record = PlaybackAttemptHistory { 20L }.open(1,AttemptEngine.MEDIA3,AttemptDns.SYSTEM)
        val access = MediaHttpAccess(MediaHttpPermit(), resource = "HLS", connectionTrace = { record })
        MockWebServer().use { entry -> MockWebServer().use { end ->
            end.enqueue(MockResponse().setResponseCode(404))
            val client = PlayerPlaybackNetworking.createHttpClient(
                mapOf("Origin" to site, "Referer" to "$site/secret","Cookie" to "cookie=secret"),
                sourceUrl = entry.url("/index.m3u8").toString(), httpAccess = access)
            client.newCall(Request.Builder().url(end.url("/secret?token=test")).build()).execute().close()
            assertNull(end.takeRequest().getHeader("Origin"))
            val url = entry.url("/file.mp4")
            val direct = PlayerPlaybackNetworking.createHttpClient(sourceUrl=url.toString(),
                httpAccess=access.copy(resource="progressive"))
            for (tag in listOf("secret","different")) {
                entry.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range","bytes 0-2/20")
                    .setHeader("ETag","\"$tag\"").setHeader("Content-Type","video/mp4").setBody("abc"))
                val call = direct.newCall(Request.Builder().url(url).header("Range","bytes=0-2").build())
                if (tag=="secret") call.execute().close() else {
                    val failure = assertThrows(MediaIntervalFailure::class.java) { call.execute().close() }
                    assertEquals(IntervalIssue.ETAG,failure.reason)
                }
            }
        }}
        val fields = record.snapshot(21).logAttempt(0).mediaDetails
        assertTrue(fields.any { "Origin retido" in it && "Referer retido" in it })
        assertTrue(fields.any { "ETag" in it })
        assertFalse(fields.any { "example.org" in it || "secret" in it || "different" in it })
        record.close()
        record.intervalIssue(IntervalIssue.RANGE)
        assertEquals(fields,record.snapshot(22).mediaDetails)
    }

    @Test fun aFileChangeMayOnlyRestartOncePerSession() {
        val session = PlaybackRecoverySession()
        assertTrue(session.reserveFileRestart())
        assertFalse(session.reserveFileRestart())
        session.reset()
        assertTrue(session.reserveFileRestart())
        val error = androidx.media3.common.PlaybackException("changed", MediaIntervalFailure(IntervalIssue.ETAG),
            androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        assertFalse(isRetryablePlaybackError(error))
    }

    @Test fun emptyRenewalKeepsTheIdleLiveTransportOnSecondMiss() = runTest {
        PlaybackSourceRenewalControllerTest().withMocks {
            val h = PlaybackSourceRenewalControllerTest.Harness(this)
            val c = h.controller
            val player = mockk<ExoPlayer>(relaxed = true)
            val manifest = mockk<androidx.media3.exoplayer.hls.HlsManifest>()
            val active = mockk<PlaybackHttpAttempt>(relaxed=true)
            every { c.exoHttpAttempt } returns active
            every { active.transportCancelled } returns false
            every { c._exoPlayer } returns player
            every { player.currentManifest } returns manifest
            every { player.playbackState } returns Player.STATE_IDLE
            val error = androidx.media3.exoplayer.ExoPlaybackException.createForSource(
                java.io.IOException(),androidx.media3.common.PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
            every { player.playerError } returns error
            c.playbackRecoverySession.continuity.observeWindow(1,true,true,true,60000)
            coEvery { h.repo.renewRejectedSource(h.request) } returns com.nuvio.tv.domain.repository.AddonSourceRenewal(emptyList())
            try {
                for (delay in listOf(2000L,5000L)) {
                    assertTrue(h.fail(true,RejectedMediaResource.SEGMENT))
                    advanceTimeBy(delay)
                    runCurrent()
                }
                coVerify(exactly=1) { h.repo.renewRejectedSource(h.request) }
                verify(exactly=2) { player.prepare() }
                verify(exactly=0) { active.cancelTransport() }
                verify(exactly=0) { player.stop() }
            } finally { c.cancelPlaybackSourceRenewal() }
        }
    }


    @Test fun scopedTlsDelegationRespectsPublicSuffixAndPorts() {
        val a = okhttp3.HttpUrl.Builder().scheme("https").host("media.example.co.uk").build()
        fun allowed(host: String, port: Int = 443, scheme: String = "https") =
            com.nuvio.tv.core.network.trustedMediaRoute(a,a.newBuilder().scheme(scheme).host(host).port(port).build(),false)
        assertTrue(allowed("edge.example.co.uk"))
        assertFalse(allowed("evil-example.co.uk"))
        assertFalse(allowed("example.co.uk.other.net"))
        assertFalse(allowed("example.co.uk",8443))
        assertFalse(allowed("example.co.uk",80,"http"))
        assertFalse(com.nuvio.tv.core.network.trustedMediaRoute(
            a.newBuilder().host("one.github.io").build(), a.newBuilder().host("two.github.io").build(),false))
    }

    @Test fun missingParameterSetsAreRecoveredFromRealBytesAndRetryUsesPhysicalOffset() {
        val fixture = PlaybackRedirectTest()
        fixture.installUriFixture()
        try {
            MockWebServer().use { server ->
                val first = HlsParameterSetInitTest.segment(true)
                val missing = HlsParameterSetInitTest.segment(false)
                val init = HlsParameterSetInit.buildInitSegment(HlsParameterSetInit.scanSegmentHead(first)!!)!!
                val playlist = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\na.ts\n#EXTINF:4,\nb.ts\n#EXT-X-ENDLIST\n"
                val entry = server.url("/vod.m3u8").toString()
                val a = server.url("/a.ts").toString()
                val b = server.url("/b.ts").toString()
                fun response(data: ByteArray) = MockResponse().setBody(Buffer().write(data))
                for (seek in listOf(false,true)) {
                    val f = HlsParameterSetInitDataSource.Factory(PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl=entry))
                    server.enqueue(MockResponse().setBody(playlist))
                    f.createDataSource().load(entry)
                    assertEquals("/vod.m3u8",server.takeRequest().path)
                    if (!seek) {
                        server.enqueue(response(first))
                        assertArrayEquals(first,f.createDataSource().load(a))
                        assertNull(server.takeRequest().getHeader("Range"))
                    }
                    server.enqueue(response(missing))
                    if (seek) server.enqueue(response(first))
                    assertArrayEquals(init + missing,f.createDataSource().load(b))
                    assertEquals("/b.ts",server.takeRequest().path)
                    if (seek) {
                        val head = server.takeRequest()
                        assertEquals("/a.ts",head.path)
                        assertEquals("bytes=0-65535",head.getHeader("Range"))
                    }
                    val tail = missing.copyOfRange(188,missing.size)
                    server.enqueue(response(tail).setResponseCode(206)
                        .setHeader("Content-Range","bytes 188-" + (missing.size - 1) + "/" + missing.size))
                    assertArrayEquals(tail,f.createDataSource().load(b,init.size+188L))
                    assertEquals("bytes=188-",server.takeRequest().getHeader("Range"))
                    server.enqueue(response(first))
                    assertArrayEquals(first,f.createDataSource().load(b))
                    assertEquals("/b.ts",server.takeRequest().path)
                }
            }
        } finally { fixture.removeUriFixture() }
    }

    @Test fun changedFileReopensOnlyUncachedVodAtTheCorrectTime() = runTest {
        val targets = arrayOf("com.nuvio.tv.ui.screens.player.PlayerRuntimeControllerLifecycleKt",
            "com.nuvio.tv.ui.screens.player.PlayerRuntimeControllerInitializationKt")
        mockkStatic(*targets)
        try {
            PlaybackSourceRenewalControllerTest().withMocks {
                val h = PlaybackSourceRenewalControllerTest.Harness(this)
                val c = h.controller
                every { c.hasRenderedFirstFrame } returns true
                every { c._exoPlayer } returns mockk<ExoPlayer>(relaxed=true) { every { duration } returns 80000L }
                every { c.releasePlayer(false,false,true) } just Runs
                every { c.reinitializeCurrentStream(false,true) } just Runs
                fun fail(issue: IntervalIssue, live: Boolean = false): Boolean {
                    val error = androidx.media3.common.PlaybackException("interval", MediaIntervalFailure(issue),
                        androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
                    return c.handleNetworkPlaybackFailure(error,"test",42000,live,false,null,null)
                }
                try {
                    assertFalse(fail(IntervalIssue.RANGE))
                    assertFalse(fail(IntervalIssue.SIZE))
                    assertFalse(fail(IntervalIssue.ETAG,true))
                    every { c.mediaSourceFactory.vodCacheEnabled } returns true
                    assertFalse(fail(IntervalIssue.ETAG))
                    every { c.mediaSourceFactory.vodCacheEnabled } returns false
                    every { c.mediaSourceFactory.useParallelConnections } returns false
                    assertTrue(fail(IntervalIssue.ETAG))
                    advanceTimeBy(2001)
                    assertEquals(42000L,h.state.value.pendingSeekPosition)
                    verify(exactly=1) { c.reinitializeCurrentStream(false,true) }
                    assertFalse(fail(IntervalIssue.ETAG))
                    assertNull(c.playbackRecovery)
                } finally { c.cancelPlaybackSourceRenewal() }
            }
        } finally { unmockkStatic(*targets) }
    }

    @Test fun thirdAdaptiveSegmentOnDelegatedTlsServerDoesNotNeedASecondAttempt() {
        val fixture = PlaybackRedirectTest()
        fixture.installUriFixture()
        try {
            val tls = PlaybackRedirectTest.TlsFixture()
            val chunk = checkNotNull(javaClass.getResourceAsStream("/playback-redirect-segment.ts")).use { it.readBytes() }
            for (type in listOf("HLS","DASH")) tls.server().use { source -> tls.server().use { cdn ->
                val origin = source.url("/").newBuilder().host("127.0.0.1").build()
                val target = cdn.url("/third.ts").newBuilder().host("127.0.0.1").build()
                val entry = origin.resolve(if (type == "HLS") "list.m3u8" else "list.mpd")!!.toString()
                val access = MediaHttpAccess(MediaHttpPermit(),resource=type)
                val http = PlayerPlaybackNetworking.createHttpDataSourceFactory(
                    mapOf("Origin" to site, "Referer" to "https://tv.example.org/", "Authorization" to "private",
                        "Cookie" to "private","X-Test" to "private"),sourceUrl=entry,baseClient=tls.client(),httpAccess=access)
                val f = if (type=="HLS") HlsParameterSetInitDataSource.Factory(http) else http
                cdn.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        if (request.getHeader("Origin") != site || request.getHeader("Referer") != "https://tv.example.org/") {
                            return MockResponse().setResponseCode(404)
                        }
                        return MockResponse().setBody(Buffer().write(chunk))
                    }
                }
                for (number in 1..3) {
                    source.enqueue(if (number == 3) MockResponse().setResponseCode(307).setHeader("Location",target)
                        else MockResponse().setBody(Buffer().write(chunk)))
                    assertArrayEquals(chunk,f.createDataSource().load(origin.resolve("$number.ts")!!.toString()))
                }
                assertEquals(3,source.requestCount)
                assertEquals(1,cdn.requestCount)
                val last = cdn.takeRequest()
                for (header in listOf("Authorization","Cookie","X-Test")) assertNull(last.getHeader(header))
            }}
        } finally { fixture.removeUriFixture() }
    }
}
