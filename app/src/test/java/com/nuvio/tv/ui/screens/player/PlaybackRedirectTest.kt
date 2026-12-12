package com.nuvio.tv.ui.screens.player

import android.content.Context
import android.net.Uri
import android.text.TextUtils
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import androidx.media3.exoplayer.upstream.ParsingLoadable
import com.nuvio.tv.core.network.MediaRedirectFailure
import com.nuvio.tv.core.network.MediaRedirectStop
import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import com.nuvio.tv.core.network.MediaHttpPermitState
import com.nuvio.tv.core.util.findCause
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpModeFixture
import com.nuvio.tv.data.remote.api.createPlaybackAddonApi
import com.nuvio.tv.data.remote.api.getStreamsForPlayback
import com.nuvio.tv.domain.model.Stream
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.SocketTimeoutException
import java.security.KeyStore
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Request
import okhttp3.ResponseBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PlaybackRedirectTest {
    @Test(timeout = 20_000)
    fun `every playback mode retires late media bodies while the next source can load`() = runBlocking {
        PlaybackHttpModeFixture().use { settings ->
            for (mode in listOf(PlaybackHttpMode.BLOCK, PlaybackHttpMode.ASK, PlaybackHttpMode.ALLOW)) {
                settings.save(mode)
                TlsFixture().let { tls -> tls.server().use { server ->
                    val bodyReading = java.util.concurrent.CountDownLatch(2)
                    val active = java.util.concurrent.atomic.AtomicInteger()
                    val peak = java.util.concurrent.atomic.AtomicInteger()
                    val completed = java.util.concurrent.ConcurrentLinkedQueue<String>()
                    val received = java.util.concurrent.ConcurrentLinkedQueue<String>()
                    server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                        override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                            val path = request.path.orEmpty()
                            received += path
                            return when {
                                path.startsWith("/old") -> MockResponse().setBody("x".repeat(16_384))
                                    .throttleBody(1, 1, SECONDS)
                                path == "/new/range" -> MockResponse().setResponseCode(206)
                                    .setHeader("Content-Range", "bytes 4-7/8").setBody("1234")
                                else -> MockResponse().setBody("resource")
                            }
                        }
                    }
                    val client = tls.client().newBuilder().addNetworkInterceptor { chain ->
                        val path = chain.request().url.encodedPath
                        peak.accumulateAndGet(active.incrementAndGet(), ::maxOf)
                        val done = java.util.concurrent.atomic.AtomicBoolean(false)
                        fun finish() {
                            if (done.compareAndSet(false, true)) {
                                completed += path
                                active.decrementAndGet()
                            }
                        }
                        try {
                            val response = chain.proceed(chain.request())
                            val original = requireNotNull(response.body)
                            response.newBuilder().body(object : ResponseBody() {
                                private val body = object : ForwardingSource(original.source()) {
                                    override fun read(sink: Buffer, byteCount: Long): Long = try {
                                        val size = super.read(sink, byteCount)
                                        if (path.startsWith("/old") && doneReading.compareAndSet(false, true)) bodyReading.countDown()
                                        if (size == -1L) finish()
                                        size
                                    } catch (e: IOException) {
                                        finish()
                                        throw e
                                    }

                                    private val doneReading = java.util.concurrent.atomic.AtomicBoolean(false)

                                    override fun close() {
                                        try { super.close() } finally { finish() }
                                    }
                                }.buffer()

                                override fun contentType() = original.contentType()
                                override fun contentLength() = original.contentLength()
                                override fun source() = body
                            }).build()
                        } catch (e: Exception) {
                            finish()
                            throw e
                        }
                    }.build()
                    val consent = PlaybackHttpConsent()
                    suspend fun start() = checkNotNull(consent.openAttempt(consent.beginAttempt(), settings.preferences) { true })
                    val old = start()
                    fun url(path: String) = server.url(path).newBuilder().host("127.0.0.1").build().toString()
                    val origin = url("/manifest")
                    fun factory(attempt: PlaybackHttpAttempt) = PlayerPlaybackNetworking.createHttpDataSourceFactory(
                        sourceUrl = origin, baseClient = client, httpAccess = attempt.access)
                    val oldFactory = factory(old)
                    fun readPath(factory: DataSource.Factory, path: String): ByteArray =
                        if (path.endsWith("/range")) read(factory, url(path), position = 4, length = 4).first
                        else read(factory, url(path)).first
                    val blocked = listOf("/old/video", "/old/audio").map { path ->
                        async(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching { readPath(oldFactory, path) }
                        }
                    }
                    val started = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { bodyReading.await(5, SECONDS) }
                    val failures = blocked.filter { it.isCompleted }.map { it.await().exceptionOrNull()?.toString() }
                    assertTrue("$mode bodies=$bodyReading requests=$received failures=$failures", started)
                    assertEquals(2, active.get())
                    val next = start()
                    withTimeout(2_000) { blocked.forEach { assertTrue(it.await().exceptionOrNull() is IOException) } }
                    assertEquals(0, active.get())
                    assertThrows(IOException::class.java) { readPath(oldFactory, "/old/retry") }
                    val nextFactory = factory(next)
                    for (path in listOf("/new/manifest", "/new/playlist", "/new/key", "/new/segment", "/new/range")) {
                        assertTrue(readPath(nextFactory, path).isNotEmpty())
                    }
                    assertEquals(7, received.size)
                    assertEquals(received.toSet(), completed.toSet())
                    assertEquals(2, peak.get())
                    assertEquals(0, active.get())
                    consent.endSource()
                } }
            }
        }
    }

    @Test(timeout = 15000)
    fun `opaque recovery trusts MP4 HEAD while a bounded prefix separates HLS DASH and IPTV`() = runBlocking {
        val fixtures = listOf(
            "#EXTM3U\n#EXT-X-TARGETDURATION:2\n" to MimeTypes.APPLICATION_M3U8,
            "<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\">" to MimeTypes.APPLICATION_MPD,
            "#EXTM3U\n#EXTINF:-1,Channel\nstream\n" to null,
            "\u0000\u0000\u0000\u0018ftypisom" to null
        )
        server().use { server ->
            val url = server.url("/opaque").toString()
            val access = MediaHttpAccess(MediaHttpPermit())
            assertNull(PlayerMediaSourceFactory.probeMimeType(url, emptyMap()))
            assertEquals(0, server.requestCount)
            for ((body, expected) in fixtures) {
                server.enqueue(MockResponse().setHeader("Content-Type", "video/mp4"))
                server.enqueue(MockResponse().setHeader("Content-Type", "video/mp4").setBody(body))
                assertEquals(MimeTypes.VIDEO_MP4, PlayerMediaSourceFactory.probeNetworkMimeType(url, httpAccess = access))
                assertEquals("HEAD", server.takeRequest(2, SECONDS)?.method)
                // Test-only comparison after the failed opening. Never sent by the release player.
                val client = PlayerPlaybackNetworking.createHttpClient(sourceUrl = url, httpAccess = access)
                client.newCall(Request.Builder().url(url).header("Range", "bytes=0-511").build()).execute().use {
                    val inspector = ManifestPrefix()
                    assertEquals(expected, inspector.probeMimeType(it.body!!.byteStream()::read))
                    assertTrue(inspector.size <= 512)
                }
                assertEquals("bytes=0-511", server.takeRequest(2, SECONDS)?.getHeader("Range"))
            }
            assertEquals(8, server.requestCount)
        }
    }

    @Test(timeout = 20000)
    fun c17RefusedRangeAndTimeoutDoNotPoisonNextOpen() {
        server().use { server ->
            val entry = server.url("/movie.mp4").toString()
            val base = PlayerPlaybackNetworking.playbackHttpClient.newBuilder()
                .readTimeout(800, java.util.concurrent.TimeUnit.MILLISECONDS)
                .retryOnConnectionFailure(false).build()
            fun open() = PlayerPlaybackNetworking.createHttpClient(sourceUrl = entry,
                baseClient = base, httpAccess = MediaHttpAccess(MediaHttpPermit()))
                .newCall(Request.Builder().url(entry).header("Range","bytes=5-").build())
            server.enqueue(MockResponse().setResponseCode(416).setHeader("Content-Range","bytes */4"))
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range","bytes 5-7/8").setBody("567"))
            open().execute().use { assertEquals(416,it.code) }
            assertThrows(SocketTimeoutException::class.java) { open().execute().close() }
            open().execute().use {
                assertEquals(206,it.code)
                assertEquals("567",it.body.string())
            }
            assertEquals(3,server.requestCount)
            repeat(3) { assertEquals("bytes=5-",server.takeRequest(1,SECONDS)?.getHeader("Range")) }
        }
    }

    @Before fun installUriFixture() {
        mockkStatic(Uri::class)
        every { Uri.parse(any()) } answers {
            val url = firstArg<String>()
            val parsed = url.toHttpUrlOrNull()
            mockk<Uri>(relaxed = true) {
                every { this@mockk.toString() } returns url
                every { scheme } returns parsed?.scheme
                every { path } returns parsed?.encodedPath
                every { host } returns parsed?.host
            }
        }
    }

    @After fun removeUriFixture() = unmockkStatic(Uri::class)

    @Test(timeout = 15_000)
    fun `format recovery recognizes a fragmented UTF-8 HLS playlist served as text`() = runBlocking {
        server().use { server ->
            val entry = server.url("/entry.txt?sig=test%2B1").toString()
            server.enqueue(MockResponse().setHeader("Content-Type", "text/plain"))
            server.enqueue(MockResponse().setHeader("Content-Type", "text/plain")
                .setChunkedBody(Buffer().writeUtf8("\uFEFF \t\r\n#EXTM3U\n#EXT-X-VERSION:3\n"), 1)
                .throttleBody(1, 2, java.util.concurrent.TimeUnit.MILLISECONDS))
            assertEquals(MimeTypes.APPLICATION_M3U8, PlayerMediaSourceFactory.probeNetworkMimeType(
                entry, httpAccess = MediaHttpAccess(MediaHttpPermit()),
            ))
            listOf("HEAD", "GET").forEach { method ->
                val request = server.takeRequest(2, SECONDS)!!
                assertEquals(method, request.method)
                assertEquals("/entry.txt?sig=test%2B1", request.path)
                assertEquals(if (method == "GET") "bytes=0-2048" else null, request.getHeader("Range"))
            }
        }
    }

    @Test(timeout = 15_000)
    fun `an opaque signed HLS redirect is probed and then parsed using the final manifest base`() = runBlocking {
        val tls = TlsFixture()
        val manifest = "\uFEFF \r\n #EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4.0,\npart.ts?sig=part%2B1\n#EXT-X-ENDLIST\n"
        tls.server().use { source -> server().use { edge ->
            val entry = source.url("/live?sig=original%2B1").newBuilder().host("127.0.0.1").build()
            val destination = edge.url("/session/entry?sig=edge%2B2")
            val headers = mapOf("Authorization" to "Bearer fixture", "User-Agent" to "fixture-player")
            val access = MediaHttpAccess(MediaHttpPermit())
            val androidContext = mockk<Context>(relaxed = true) { every { applicationContext } returns this }
            repeat(3) { source.enqueue(redirect(307, destination.toString())) }
            edge.enqueue(MockResponse().setHeader("Content-Type", "application/octet-stream"))
            repeat(2) { edge.enqueue(MockResponse().setHeader("Content-Type", "text/plain")
                .setChunkedBody(Buffer().writeUtf8(manifest), 2)) }

            val rawParser = HlsPlaylistParser()
            assertThrows(ParserException::class.java) { rawParser.parse(Uri.parse(destination.toString()), manifest.byteInputStream()) }
            assertEquals(MimeTypes.APPLICATION_M3U8,
                PlayerMediaSourceFactory.probeNetworkMimeType(entry.toString(), headers, access, tls.client()))
            val factory = PlayerMediaSourceFactory.createAdaptiveDataSourceFactory(androidContext, entry.toString(), headers,
                true, access, tls.client())
            assertEquals(2, source.requestCount)
            val result = ParsingLoadable.load(factory.createDataSource(), HlsPlaylistParser(), Uri.parse(entry.toString()),
                C.DATA_TYPE_MANIFEST) as HlsMediaPlaylist
            assertEquals(destination.toString(), result.baseUri)
            assertEquals(edge.url("/session/part.ts?sig=part%2B1"), destination.resolve(result.segments.single().url))
            repeat(3) {
                val original = source.takeRequest(2, SECONDS)!!
                assertEquals("/live?sig=original%2B1", original.path)
                assertEquals("Bearer fixture", original.getHeader("Authorization"))
                val forwarded = edge.takeRequest(2, SECONDS)!!
                assertEquals("/session/entry?sig=edge%2B2", forwarded.path)
                assertEquals("fixture-player", forwarded.getHeader("User-Agent"))
                assertNull(forwarded.getHeader("Authorization"))
            }
            val key = "\uFEFF#EXTM3U\n01234".toByteArray()
            assertEquals(16, key.size)
            edge.enqueue(MockResponse().setChunkedBody(Buffer().write(key), 2))
            // Keys use the same Media3 gzip flag. An encrypted resource is not a playlist.
            val data = factory.createDataSource()
            try {
                data.open(DataSpec.Builder().setUri(Uri.parse(edge.url("/key").toString()))
                    .setFlags(DataSpec.FLAG_ALLOW_GZIP).build())
                assertArrayEquals(key, androidx.media3.datasource.DataSourceUtil.readToEnd(data))
            } finally {
                data.close()
            }
        } }
    }

    @Test(timeout = 15_000)
    fun `opaque binary and plain IPTV M3U do not get classified as HLS`() = runBlocking {
        server().use { server ->
            val plain = "#EXTM3U\n#EXTINF:-1,Fixture channel\nhttp://fixture.invalid/channel\n"
            val bodies = listOf(Buffer().write(byteArrayOf(0, 1, 2, 3, 0xff.toByte())), Buffer().writeUtf8(plain))
            for (body in bodies) {
                server.enqueue(MockResponse().setHeader("Content-Type", "application/octet-stream"))
                server.enqueue(MockResponse().setHeader("Content-Type", "text/plain").setBody(body))
                val mime = PlayerMediaSourceFactory.probeNetworkMimeType(
                    server.url("/opaque").toString(), httpAccess = MediaHttpAccess(MediaHttpPermit()),
                )
                assertFalse(mime == MimeTypes.APPLICATION_M3U8)
            }
            assertEquals(4, server.requestCount)
        }
    }

    @Test(timeout = 15_000)
    fun `format recovery rejects non manifests and preserves DASH inference`() = runBlocking {
        server().use { server ->
            val entry = server.url("/resource").toString()
            val cases = listOf("\uFEFF #EXTM3" to null, "<html>Service unavailable</html>" to null,
                "{\"result\":\"#EXTM3U\"}" to null, "" to null,
                "<?xml version=\"1.0\"?>\n<!-- fixture -->\n<MPD xmlns=\"urn:test\">" to MimeTypes.APPLICATION_MPD)
            for ((body, expected) in cases) {
                server.enqueue(MockResponse().setHeader("Content-Type", "text/plain"))
                server.enqueue(MockResponse().setHeader("Content-Type", "text/plain").setChunkedBody(body, 1))
                assertEquals(expected, PlayerMediaSourceFactory.probeNetworkMimeType(entry, httpAccess = MediaHttpAccess.STRICT))
            }
        }
    }

    @Test(timeout = 10_000)
    fun `cancelling recovery cancels the HTTP call while its prefix is still being read`() = runBlocking {
        server().use { server ->
            val reading = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val baseClient = PlayerPlaybackNetworking.playbackHttpClient.newBuilder()
                .eventListener(object : EventListener() {
                    override fun canceled(call: Call) { cancelled.complete(Unit) }
                })
                .addNetworkInterceptor { chain ->
                    val response = chain.proceed(chain.request())
                    val original = response.body
                    if (response.request.method != "GET" || original == null) response
                    else response.newBuilder().body(object : ResponseBody() {
                        private val source = object : ForwardingSource(original.source()) {
                            override fun read(sink: Buffer, byteCount: Long): Long {
                                reading.complete(Unit)
                                return super.read(sink, byteCount)
                            }
                        }.buffer()

                        override fun contentType() = original.contentType()
                        override fun contentLength() = original.contentLength()
                        override fun source() = source
                    }).build()
                }.build()
            server.enqueue(MockResponse())
            server.enqueue(MockResponse().setHeader("Content-Type", "text/plain")
                .setChunkedBody(Buffer().writeUtf8("#EXTM3U\n"), 1).throttleBody(1, 250, java.util.concurrent.TimeUnit.MILLISECONDS))
            val probe = launch {
                PlayerMediaSourceFactory.probeNetworkMimeType(server.url("/resource").toString(),
                    httpAccess = MediaHttpAccess.STRICT, baseClient = baseClient)
            }
            withTimeout(4_000) { reading.await() }
            probe.cancelAndJoin()
            withTimeout(1_000) { cancelled.await() }
            assertEquals(2, server.requestCount)
        }
    }

    @Test(timeout = 20_000)
    fun `a rejected source or episode selection leaves the current live transport authorized`() = runBlocking {
        val tls = TlsFixture()
        PlaybackHttpModeFixture().use { settings ->
            settings.save(PlaybackHttpMode.ALLOW)
            settings.reopen()
            val consent = PlaybackHttpConsent()
            val generation = consent.beginAttempt()
            val attempt = requireNotNull(consent.openAttempt(generation, settings.preferences) { true })
            val controller = mockk<PlayerRuntimeController>(relaxed = true)
            every { controller.playbackHttpConsent } returns consent
            every { controller.sourceStreamsScope } returns null
            every { controller._uiState } returns MutableStateFlow(PlayerUiState())
            val unusable = Stream(null, null, null, null, null, null, null, null, null, "fixture", null)
            tls.server().use { secure -> server().use { cleartext ->
                val entry = secure.url("/live-refresh.m3u8").newBuilder().host("127.0.0.1").toString()
                val factory = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = entry,
                    baseClient = tls.client(), httpAccess = attempt.access)
                repeat(6) {
                    secure.enqueue(MockResponse().setBody("#EXTM3U\n# refresh $it\n"))
                    assertTrue(read(factory, entry).first.toString(Charsets.UTF_8).startsWith("#EXTM3U"))
                }

                controller.switchToSourceStream(unusable)
                controller.switchToEpisodeStream(unusable, continuingSelection = true)
                secure.enqueue(redirect(307, cleartext.url("/rotated.m3u8").toString()))
                cleartext.enqueue(MockResponse().setBody("#EXTM3U\n# after rejected replacements\n"))
                assertTrue(read(factory, entry).first.toString(Charsets.UTF_8).contains("after rejected replacements"))
                assertEquals(generation, consent.generation)
                assertEquals(1, cleartext.requestCount)
            } }
        }
    }

    @Test(timeout = 25_000)
    fun `saved ALLOW covers live HLS refreshes with late moves between three origins`() = runBlocking {
        val tls = TlsFixture()
        PlaybackHttpModeFixture().use { settings ->
            settings.save(PlaybackHttpMode.ALLOW)
            settings.reopen()
            val consent = PlaybackHttpConsent()
            val generation = consent.beginAttempt()
            val attempt = requireNotNull(consent.openAttempt(generation, settings.preferences) { true })
            val androidContext = mockk<Context>(relaxed = true) { every { applicationContext } returns this }
            tls.server().use { a -> tls.server().use { b -> server().use { c ->
                val entry = a.url("/live/index.m3u8").newBuilder().host("127.0.0.1").build()
                val audio = entry.resolve("audio.m3u8")!!
                val key = c.url("/protected-key?k=fixture%2B1")
                val demoKey = ByteArray(16) { it.toByte() }
                val access = attempt.access.copy(resource = "HLS")
                val headers = mapOf("Authorization" to "Bearer fixture", "Cookie" to "key=fixture")
                val factory = PlayerMediaSourceFactory.createAdaptiveDataSourceFactory(
                    androidContext, entry.toString(), headers, true, access, tls.client(),
                )
                a.enqueue(MockResponse().setHeader("Content-Type", "application/x-mpegurl").setBody(
                    "#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aud\",NAME=\"Alternate\",URI=\"audio.m3u8\"\n" +
                        "#EXT-X-STREAM-INF:BANDWIDTH=12000,CODECS=\"avc1.42C00A,mp4a.40.2\",AUDIO=\"aud\"\nvideo.m3u8\n"
                ))
                val (entryBytes, entryUri) = read(factory, entry.toString())
                mockkStatic(TextUtils::class)
                try {
                    every { TextUtils.isEmpty(any()) } answers { firstArg<CharSequence?>().isNullOrEmpty() }
                    val master = HlsPlaylistParser().parse(Uri.parse(entryUri), entryBytes.inputStream())
                        as androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
                    assertEquals(audio.toString(), master.audios.single().url.toString())
                } finally {
                    unmockkStatic(TextUtils::class)
                }

                repeat(10) { refresh ->
                    if (refresh == 4) {
                        settings.changeUnrelatedPreference()
                        assertSame(attempt.policy, settings.preferences.awaitPolicy())
                    }
                    if (refresh == 7) {
                        a.enqueue(MockResponse().setResponseCode(503))
                        assertThrows(IOException::class.java) { read(factory, audio.toString()) }
                    }
                    val (destination, edge) = if (refresh < 5) {
                        audio to a
                    } else {
                        val middle = c.url("/hls/relay-$refresh.m3u8")
                        val onB = b.url("/updated/$refresh/audio.m3u8").newBuilder().host("127.0.0.1").build()
                        a.enqueue(redirect(307, middle.toString()))
                        if (refresh == 9) {
                            middle to c
                        } else {
                            c.enqueue(redirect(307, onB.toString()))
                            if (refresh % 2 == 0) {
                                val onA = entry.resolve("returning/$refresh/audio.m3u8")!!
                                b.enqueue(redirect(307, onA.toString()))
                                onA to a
                            } else onB to b
                        }
                    }
                    val keyTag = if (refresh >= 5) "#EXT-X-KEY:METHOD=AES-128,URI=\"$key\"\n" else ""
                    edge.enqueue(MockResponse().setHeader("Content-Type", "application/x-mpegurl").setBody(
                        "#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:${40 + refresh}\n" +
                            keyTag + "#EXTINF:1,\npart.ts?sig=a%2Bb%3D\n"
                    ))
                    val (bytes, effective) = read(factory, audio.toString())
                    assertEquals(destination.toString(), effective)
                    val parsed = HlsPlaylistParser().parse(Uri.parse(effective), bytes.inputStream()) as HlsMediaPlaylist
                    assertEquals(40L + refresh, parsed.mediaSequence)
                    val segment = parsed.segments.single()
                    segment.fullSegmentEncryptionKeyUri?.let { keyUri ->
                        c.enqueue(MockResponse().setBody(Buffer().write(demoKey)))
                        assertArrayEquals(demoKey, read(factory, effective.toHttpUrl().resolve(keyUri)!!.toString()).first)
                    }
                    edge.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 4-7/12").setBody("4567"))
                    assertEquals("4567", read(factory, effective.toHttpUrl().resolve(segment.url)!!.toString(), 4, 4)
                        .first.toString(Charsets.UTF_8))
                }
                assertSame(attempt, consent.openAttempt(generation, settings.preferences) { true })
                assertTrue(requireNotNull(attempt.permit).active)
                for (edge in listOf(a, b, c)) {
                    repeat(edge.requestCount) {
                        val request = edge.takeRequest(2, SECONDS)!!
                        assertEquals(if (edge === a) "Bearer fixture" else null, request.getHeader("Authorization"))
                        assertEquals(if (edge === a) "key=fixture" else null, request.getHeader("Cookie"))
                        if (request.path?.contains("part.ts") == true) {
                            assertTrue(request.path!!.endsWith("?sig=a%2Bb%3D"))
                            assertEquals("bytes=4-7", request.getHeader("Range"))
                        }
                    }
                }
            } } }
        }
    }

    @Test(timeout = 20_000)
    fun `lost context diagnostics identify the factory and grant one recovery on the current source`() = runBlocking {
        val tls = TlsFixture()
        PlaybackHttpModeFixture().use { settings ->
            settings.save(PlaybackHttpMode.ALLOW)
            val policy = settings.preferences.awaitPolicy()
            val consent = PlaybackHttpConsent()
            val active = requireNotNull(consent.openAttempt(consent.beginAttempt(), settings.preferences) { true })
            tls.server().use { secure -> server().use { cleartext ->
                val entry = secure.url("/entry?private=fixture-signed").newBuilder().host("127.0.0.1").toString()
                val destination = cleartext.url("/video?key=fixture-destination")
                // Deliberately replace the permit with an absent one while keeping the factory generation.
                val missing = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = entry, baseClient = tls.client(),
                    httpAccess = active.access.copy(permit = null, resource = "HLS"))
                secure.enqueue(redirect(307, destination.toString()))
                val fault = failure(missing, entry, MediaRedirectStop.DOWNGRADE)
                val captured = requireNotNull(fault.httpAccess)
                assertEquals(active.generation, captured.generation)
                assertEquals("ALLOW", captured.capturedMode)
                assertEquals(MediaHttpPermitState.ABSENT, captured.permitState)
                assertEquals("HLS", captured.resource)
                assertFalse(requireNotNull(fault.message).contains("fixture-"))
                assertTrue(consent.reserveHttpContextRecovery(active, fault, policy))
                assertFalse(consent.reserveHttpContextRecovery(active, fault, policy))

                val next = requireNotNull(consent.openAttempt(consent.beginAttempt(), settings.preferences) { true })
                assertFalse(requireNotNull(active.permit).active)
                assertFalse(consent.reserveHttpContextRecovery(next, fault, policy))
                val repaired = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = entry,
                    baseClient = tls.client(), httpAccess = next.access)
                secure.enqueue(redirect(307, destination.toString()))
                cleartext.enqueue(MockResponse().setBody("recovered"))
                assertEquals("recovered", read(repaired, entry).first.toString(Charsets.UTF_8))
                assertEquals(1, cleartext.requestCount)
            } }
        }
    }

    @Test(timeout = 20_000)
    fun `persisted modes govern the first production data source and direct cleartext resources`() = runBlocking {
        val tls = TlsFixture()
        PlaybackHttpModeFixture().use { settings ->
            settings.save(PlaybackHttpMode.ALLOW)
            settings.reopen()
            tls.server().use { secure -> server().use { cleartext ->
                val entry = secure.url("/episode").newBuilder().host("127.0.0.1").toString()
                val resource = cleartext.url("/media?sig=sample%2B1")
                val consent = PlaybackHttpConsent()
                val attempt = consent.beginAttempt()
                val initial = requireNotNull(consent.openAttempt(attempt, settings.preferences) { true })
                assertEquals(PlaybackHttpMode.ALLOW, initial.policy.mode)
                val allowed = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = entry,
                    baseClient = tls.client(), httpAccess = initial.access)
                secure.enqueue(redirect(307, resource.toString()))
                cleartext.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 4-7/10").setBody("4567"))
                cleartext.enqueue(MockResponse().setBody("direct"))
                assertEquals("4567", read(allowed, entry, 4, 4).first.toString(Charsets.UTF_8))
                assertEquals("direct", read(allowed, resource.toString()).first.toString(Charsets.UTF_8))
                assertNull(consent.currentOffer())
                assertEquals("bytes=4-7", cleartext.takeRequest(2, SECONDS)!!.getHeader("Range"))

                repeat(3) { index ->
                    // Manual source, episode and the next title all use the same end/begin boundary.
                    val previous = requireNotNull(consent.permit)
                    consent.endSource()
                    assertFalse(previous.active)
                    val next = requireNotNull(consent.openAttempt(consent.beginAttempt(), settings.preferences) { true })
                    assertTrue(requireNotNull(next.permit).active)
                    assertNull(consent.currentOffer())
                    val nextFactory = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = entry,
                        baseClient = tls.client(), httpAccess = next.access)
                    cleartext.enqueue(MockResponse().setBody("next$index"))
                    assertEquals("next$index", read(nextFactory, resource.toString()).first.toString(Charsets.UTF_8))
                }

                for (mode in listOf(PlaybackHttpMode.BLOCK, PlaybackHttpMode.ASK)) {
                    consent.endSource()
                    settings.save(mode)
                    val strictAttempt = consent.beginAttempt()
                    val strict = requireNotNull(consent.openAttempt(strictAttempt, settings.preferences) { true })
                    assertNull(strict.permit)
                    val strictFactory = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = entry, baseClient = tls.client())
                    secure.enqueue(redirect(307, resource.toString()))
                    for ((url, reason) in listOf(entry to MediaRedirectStop.DOWNGRADE,
                        resource.toString() to MediaRedirectStop.INSECURE_RESOURCE)) {
                        failure(strictFactory, url, reason)
                        consent.recordHttpBlock(strictAttempt, reason)
                        assertEquals(mode == PlaybackHttpMode.ASK, consent.currentOffer() != null)
                    }
                    assertEquals(5, cleartext.requestCount)
                }
            } }
        }
    }

    @Test(timeout = 20_000)
    fun `a saved revocation stops a pending load and old factories stay revoked on subsequent saves`() = runBlocking {
        val tls = TlsFixture()
        PlaybackHttpModeFixture().use { settings ->
            tls.server().use { secure -> server().use { cleartext ->
                val entry = secure.url("/episode").newBuilder().host("127.0.0.1").toString()
                val resource = cleartext.url("/segment")
                for ((index, nextMode) in listOf(PlaybackHttpMode.BLOCK, PlaybackHttpMode.ASK).withIndex()) {
                    settings.save(PlaybackHttpMode.ALLOW)
                    val consent = PlaybackHttpConsent()
                    val attempt = requireNotNull(consent.openAttempt(consent.beginAttempt(), settings.preferences) { true })
                    val old = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = entry,
                        baseClient = tls.client(), httpAccess = attempt.access)
                    cleartext.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
                    val executor = Executors.newSingleThreadExecutor()
                    try {
                        val result = executor.submit<Throwable?> { runCatching { read(old, resource.toString()) }.exceptionOrNull() }
                        assertNotNull(cleartext.takeRequest(4, SECONDS))
                        settings.save(nextMode)
                        assertFalse(requireNotNull(attempt.permit).active)
                        // Before the player handles the mode event, this grant already refuses HTTP.
                        failure(old, resource.toString(), MediaRedirectStop.INSECURE_RESOURCE)
                        assertTrue(consent.updatePolicy(settings.preferences.awaitPolicy()))
                        assertTrue(result.get(3, SECONDS) is IOException)
                        settings.save(PlaybackHttpMode.ALLOW)
                        assertThrows(IOException::class.java) { read(old, resource.toString()) }
                        assertEquals(index + 1, cleartext.requestCount)
                    } finally {
                        consent.endSource()
                        executor.shutdownNow()
                    }
                }

                val secureOnly = PlaybackHttpConsent()
                val initial = requireNotNull(secureOnly.openAttempt(secureOnly.beginAttempt(), settings.preferences) { true })
                val stillPlaying = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = entry,
                    baseClient = tls.client(), httpAccess = initial.access)
                settings.save(PlaybackHttpMode.BLOCK)
                assertFalse(secureOnly.updatePolicy(settings.preferences.awaitPolicy()))
                secure.enqueue(MockResponse().setBody("secure"))
                assertEquals("secure", read(stillPlaying, entry).first.toString(Charsets.UTF_8))
                failure(stillPlaying, resource.toString(), MediaRedirectStop.INSECURE_RESOURCE)

                val directLoopback = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = resource.toString(),
                    baseClient = tls.client())
                cleartext.enqueue(MockResponse().setBody("local"))
                assertEquals("local", read(directLoopback, resource.toString()).first.toString(Charsets.UTF_8))
                assertEquals(3, cleartext.requestCount)

            } }
        }
    }

    @Test(timeout = 15_000)
    fun `production data source reads byte range after a 307 upgrade`() {
        val tls = TlsFixture()
        server().use { origin -> tls.server().use { cdn ->
            val source = origin.url("/entry?ticket=local").toString()
            val target = cdn.url("/media?sig=a%2Fb%2Bq%3D&part=4").newBuilder().host("127.0.0.1").build()
            origin.enqueue(MockResponse().setResponseCode(307).setHeader("Location", target))
            cdn.enqueue(MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes 4-7/10").setBody("4567"))
            val factory = PlayerPlaybackNetworking.createHttpDataSourceFactory(
                defaultHeaders = mapOf("Authorization" to "Bearer fixture", "Cookie" to "session=fixture",
                    "Referer" to "http://fixture.invalid/private", "X-Media-Key" to "fixture",
                    "User-Agent" to "fixture-player"),
                sourceUrl = source,
                baseClient = tls.client(),
            )
            val result = read(factory, source, position = 4, length = 4)
            assertEquals("4567", result.first.toString(Charsets.UTF_8))
            assertEquals(target.toString(), result.second)
            assertEquals("Bearer fixture", origin.takeRequest(2, SECONDS)!!.getHeader("Authorization"))
            val request = cdn.takeRequest(2, SECONDS)!!
            assertEquals("GET", request.method)
            assertEquals("/media?sig=a%2Fb%2Bq%3D&part=4", request.path)
            assertEquals("bytes=4-7", request.getHeader("Range"))
            assertEquals("identity", request.getHeader("Accept-Encoding"))
            assertEquals("fixture-player", request.getHeader("User-Agent"))
            for (name in listOf("Authorization", "Cookie", "Referer", "X-Media-Key")) {
                assertEquals(null, request.getHeader(name))
            }
        } }
    }

    @Test(timeout = 15_000)
    fun `live HLS playlist uses its redirected URI and its segment follows HTTPS 308`() {
        val tls = TlsFixture()
        val fixture = requireNotNull(javaClass.getResourceAsStream("/playback-redirect-segment.ts")).use { it.readBytes() }
        server().use { http -> tls.server().use { https -> tls.server().use { cdn ->
            val entry = http.url("/open").toString()
            val master = https.url("/live/index.m3u8").newBuilder().host("127.0.0.1").build()
            val target = cdn.url("/segment.ts?sig=fixture%2B2").newBuilder().host("127.0.0.1").build()
            http.enqueue(redirect(307, master.toString()))
            https.enqueue(MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl")
                .setBody("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:1\n#EXT-X-MEDIA-SEQUENCE:12\n#EXTINF:0.35,\npart.ts\n"))
            https.enqueue(redirect(308, target.toString()))
            cdn.enqueue(MockResponse().setHeader("Content-Type", "video/mp2t").setBody(Buffer().write(fixture)))
            val factory = PlayerPlaybackNetworking.createHttpDataSourceFactory(
                mapOf("Cookie" to "session=origin"), sourceUrl = entry, baseClient = tls.client(),
            )
            val (manifest, uri) = read(factory, entry)
            assertEquals(master.toString(), uri)
            val playlist = HlsPlaylistParser().parse(Uri.parse(uri), manifest.inputStream()) as HlsMediaPlaylist
            assertFalse(playlist.hasEndTag)
            assertEquals(12L, playlist.mediaSequence)
            val (segment, servedUri) = read(factory, master.resolve(playlist.segments.single().url).toString())
            assertArrayEquals(fixture, segment)
            assertEquals(target.toString(), servedUri)
            assertEquals("session=origin", http.takeRequest(2, SECONDS)!!.getHeader("Cookie"))
            val manifestRequest = https.takeRequest(2, SECONDS)!!
            val segmentRequest = https.takeRequest(2, SECONDS)!!
            assertEquals("/live/part.ts", segmentRequest.path)
            assertNull(manifestRequest.getHeader("Cookie"))
            assertNull(segmentRequest.getHeader("Cookie"))
            assertNull(cdn.takeRequest(2, SECONDS)!!.getHeader("Cookie"))
        } } }
    }

    @Test(timeout = 15_000)
    fun `308 retains method and private headers at the same TLS origin`() {
        val tls = TlsFixture()
        tls.server().use { server ->
            val entry = server.url("/first").newBuilder().host("127.0.0.1").build()
            server.enqueue(redirect(308, "/next"))
            server.enqueue(MockResponse().setBody("ok"))
            val client = PlayerPlaybackNetworking.createHttpClient(sourceUrl = entry.toString(), baseClient = tls.client())
            val request = Request.Builder().url(entry).header("Cookie", "session=same")
                .post("synthetic body".toRequestBody()).build()
            client.newCall(request).execute().use { assertEquals("ok", it.body!!.string()) }
            repeat(2) {
                val received = server.takeRequest(2, SECONDS)!!
                assertEquals("POST", received.method)
                assertEquals("synthetic body", received.body.readUtf8())
                assertEquals("session=same", received.getHeader("Cookie"))
            }
        }
    }

    @Test(timeout = 15_000)
    fun `upgrade then TLS hop never sends a final downgrade request`() {
        val tls = TlsFixture()
        server().use { http -> tls.server().use { https -> server().use { blocked ->
            val entry = http.url("/entry").toString()
            http.enqueue(redirect(307, https.url("/first").newBuilder().host("127.0.0.1").toString()))
            https.enqueue(redirect(308, "/second"))
            https.enqueue(redirect(307, blocked.url("/private?secret=fixture-only").toString()))
            val factory = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = entry, baseClient = tls.client())
            val fault = failure(factory, entry, MediaRedirectStop.DOWNGRADE)
            assertEquals(2, fault.followedHops)
            assertEquals("https", fault.fromScheme)
            assertEquals("http", fault.toScheme)
            assertEquals(true, fault.changedOrigin)
            assertEquals(0, blocked.requestCount)
            assertFalse(fault.toString().contains("fixture-only"))
            assertFalse(LoggingDataSource.recentEvents().any { it.contains("fixture-only") })
        } } }
    }

    @Test(timeout = 15_000)
    fun `one permit follows GET and HEAD while keeping private headers at the TLS origin`() {
        val tls = TlsFixture()
        tls.server().use { secure -> server().use { cleartext ->
            val entry = secure.url("/episode").newBuilder().host("127.0.0.1").toString()
            val target = cleartext.url("/file?sig=a%2Bb%3D")
            repeat(2) { secure.enqueue(redirect(307, target.toString())) }
            cleartext.enqueue(MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes 4-7/10").setBody("4567"))
            cleartext.enqueue(MockResponse().setHeader("Content-Type", "video/mp4"))
            val headers = mapOf("Authorization" to "Bearer fixture", "Cookie" to "session=fixture",
                "Referer" to "https://fixture.invalid/private", "X-Addon-Key" to "fixture", "User-Agent" to "fixture-player")
            val permit = MediaHttpPermit()
            val factory = PlayerPlaybackNetworking.createHttpDataSourceFactory(headers, sourceUrl = entry,
                baseClient = tls.client(), httpAccess = MediaHttpAccess(permit))
            val (bytes, uri) = read(factory, entry, 4, 4)
            assertEquals("4567", bytes.toString(Charsets.UTF_8))
            assertEquals(target.toString(), uri)
            val client = PlayerPlaybackNetworking.createHttpClient(headers, sourceUrl = entry,
                baseClient = tls.client(), httpAccess = MediaHttpAccess(permit))
            client.newCall(Request.Builder().url(entry).head().build()).execute().use {
                assertEquals(target, it.request.url)
                assertEquals("video/mp4", it.header("Content-Type"))
            }
            repeat(2) {
                assertEquals("Bearer fixture", secure.takeRequest(2, SECONDS)!!.getHeader("Authorization"))
            }
            for (method in listOf("GET", "HEAD")) {
                val received = cleartext.takeRequest(2, SECONDS)!!
                assertEquals(method, received.method)
                assertEquals("/file?sig=a%2Bb%3D", received.path)
                if (method == "GET") assertEquals("bytes=4-7", received.getHeader("Range"))
                assertEquals("fixture-player", received.getHeader("User-Agent"))
                for (name in headers.keys - "User-Agent") assertNull(received.getHeader(name))
            }
            assertEquals(entry, redirectResumeUrl(entry, uri))
        } }
    }

    @Test(timeout = 15_000)
    fun `HLS authorization covers refreshed playlist and relative alternate audio plus explicit HTTP media`() {
        val tls = TlsFixture()
        val sample = requireNotNull(javaClass.getResourceAsStream("/playback-redirect-segment.ts")).use { it.readBytes() }
        tls.server().use { secure -> server().use { cleartext ->
            val entry = secure.url("/live").newBuilder().host("127.0.0.1").toString()
            val playlist = cleartext.url("/stream/index.m3u8")
            val media = cleartext.url("/segment.ts?sig=test%2F1")
            val permit = MediaHttpPermit()
            secure.enqueue(redirect(307, playlist.toString()))
            cleartext.enqueue(MockResponse().setBody("#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"audio\",NAME=\"Backup\",URI=\"audio.m3u8\"\n" +
                "#EXT-X-STREAM-INF:BANDWIDTH=12000,CODECS=\"avc1.42C00A,mp4a.40.2\",AUDIO=\"audio\"\nvideo.m3u8\n"))
            repeat(2) { load ->
                cleartext.enqueue(MockResponse().setBody("#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXT-X-MEDIA-SEQUENCE:${load + 20}\n#EXTINF:0.35,\n$media\n"))
                cleartext.enqueue(MockResponse().setBody(Buffer().write(sample)))
            }
            val factory = PlayerPlaybackNetworking.createHttpDataSourceFactory(mapOf("Cookie" to "session=fixture"),
                sourceUrl = entry, baseClient = tls.client(), httpAccess = MediaHttpAccess(permit))
            val (manifest, servedUri) = read(factory, entry)
            assertEquals(playlist.toString(), servedUri)
            mockkStatic(TextUtils::class)
            val audio = try {
                every { TextUtils.isEmpty(any()) } answers { firstArg<CharSequence?>().isNullOrEmpty() }
                val parsed = HlsPlaylistParser().parse(Uri.parse(servedUri), manifest.inputStream())
                    as androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
                parsed.audios.single().url.toString()
            } finally {
                unmockkStatic(TextUtils::class)
            }
            assertEquals(playlist.resolve("audio.m3u8").toString(), audio)
            repeat(2) { load ->
                val (audioBytes, audioUri) = read(factory, audio)
                val audioPlaylist = HlsPlaylistParser().parse(Uri.parse(audioUri), audioBytes.inputStream()) as HlsMediaPlaylist
                assertEquals(load + 20L, audioPlaylist.mediaSequence)
                assertArrayEquals(sample, read(factory, audioPlaylist.segments.single().url).first)
            }
            repeat(5) { assertNull(cleartext.takeRequest(2, SECONDS)!!.getHeader("Cookie")) }
            val strict = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = entry, baseClient = tls.client())
            failure(strict, media.toString(), MediaRedirectStop.INSECURE_RESOURCE)
            assertEquals(5, cleartext.requestCount)
        } }
    }

    @Test(timeout = 15_000)
    fun `DASH manifest and ranged resource use the same per playback grant`() {
        val tls = TlsFixture()
        tls.server().use { secure -> server().use { cleartext ->
            val entry = secure.url("/movie.mpd").newBuilder().host("127.0.0.1").toString()
            val manifest = cleartext.url("/dash/movie.mpd")
            val segment = manifest.resolve("part.m4s?sig=fixture%2B1")!!
            val mpd = """<MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static" mediaPresentationDuration="PT1S">
                <Period><AdaptationSet mimeType="video/mp4"><Representation id="1" bandwidth="1000">
                <SegmentList duration="1"><SegmentURL media="part.m4s?sig=fixture%2B1"/></SegmentList>
                </Representation></AdaptationSet></Period></MPD>""".trimIndent()
            secure.enqueue(redirect(307, manifest.toString()))
            cleartext.enqueue(MockResponse().setHeader("Content-Type", "application/dash+xml").setBody(mpd))
            cleartext.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 2-3/4").setBody("yz"))
            val factory = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = entry, baseClient = tls.client(),
                httpAccess = MediaHttpAccess(MediaHttpPermit()))
            val (xml, effective) = read(factory, entry)
            assertEquals(mpd, xml.toString(Charsets.UTF_8))
            assertEquals(manifest.toString(), effective)
            assertEquals("yz", read(factory, segment.toString(), 2, 2).first.toString(Charsets.UTF_8))
            assertEquals("/dash/movie.mpd", cleartext.takeRequest(2, SECONDS)!!.path)
            val request = cleartext.takeRequest(2, SECONDS)!!
            assertEquals("/dash/part.m4s?sig=fixture%2B1", request.path)
            assertEquals("bytes=2-3", request.getHeader("Range"))
        } }
    }

    @Test(timeout = 15_000)
    fun `revoking a playback permit interrupts a stalled load and blocks reuse by the old factory`() {
        val tls = TlsFixture()
        tls.server().use { secure -> server().use { cleartext ->
            val entry = secure.url("/episode").newBuilder().host("127.0.0.1").toString()
            secure.enqueue(redirect(307, cleartext.url("/wait").toString()))
            cleartext.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val permit = MediaHttpPermit()
            val factory = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = entry,
                baseClient = tls.client(), httpAccess = MediaHttpAccess(permit))
            val executor = Executors.newSingleThreadExecutor()
            try {
                val load = executor.submit<Throwable?> { runCatching { read(factory, entry) }.exceptionOrNull() }
                assertNotNull(cleartext.takeRequest(4, SECONDS))
                permit.revoke()
                assertTrue(load.get(3, SECONDS) is IOException)
                assertThrows(IOException::class.java) { read(factory, entry) }
                assertEquals(1, secure.requestCount)
                assertEquals(1, cleartext.requestCount)
            } finally {
                permit.revoke()
                executor.shutdownNow()
            }
        } }
    }

    @Test(timeout = 15_000)
    fun `consent does not authorize userinfo non HTTP locations or a cross origin POST`() {
        val tls = TlsFixture()
        tls.server().use { secure -> server().use { cleartext ->
            val entry = secure.url("/episode").newBuilder().host("127.0.0.1").toString()
            val permit = MediaHttpPermit()
            val factory = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = entry,
                baseClient = tls.client(), httpAccess = MediaHttpAccess(permit))
            for (invalid in listOf("file:///tmp/fixture", cleartext.url("/file").newBuilder().username("fixture").toString())) {
                secure.enqueue(redirect(307, invalid))
                failure(factory, entry, MediaRedirectStop.INVALID_LOCATION)
            }
            secure.enqueue(redirect(307, cleartext.url("/post").toString()))
            val client = PlayerPlaybackNetworking.createHttpClient(sourceUrl = entry, baseClient = tls.client(), httpAccess = MediaHttpAccess(permit))
            val rejected = assertThrows(MediaRedirectFailure::class.java) {
                client.newCall(Request.Builder().url(entry).post("fixture".toRequestBody()).build()).execute().close()
            }
            assertEquals(MediaRedirectStop.UNSAFE_METHOD, rejected.reason)
            assertEquals(0, cleartext.requestCount)
        } }
    }

    @Test(timeout = 15_000)
    fun `redirected bad certificate and bad hostname are both refused`() {
        val tls = TlsFixture()
        server().use { http -> tls.server().use { https ->
            val entry = http.url("/entry").toString()
            val validHost = https.url("/destination").newBuilder().host("127.0.0.1").build()
            http.enqueue(redirect(307, validHost.toString()))
            val permit = MediaHttpPermit()
            val stock = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = entry, httpAccess = MediaHttpAccess(permit))
            failure(stock, entry, MediaRedirectStop.TLS)
            http.enqueue(redirect(307, validHost.newBuilder().host("wrong.fixture.invalid").toString()))
            val wrongHostname = tls.client().newBuilder()
                .dns { listOf(InetAddress.getByName("127.0.0.1")) }.proxy(Proxy.NO_PROXY).build()
            val fixtureTrust = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = entry, baseClient = wrongHostname,
                httpAccess = MediaHttpAccess(permit))
            failure(fixtureTrust, entry, MediaRedirectStop.TLS)
            assertEquals(0, https.requestCount)
        } }
    }

    @Test(timeout = 15_000)
    fun `missing invalid and cyclic redirects stop without a load retry`() {
        server().use { server ->
            val entry = server.url("/entry").toString()
            val factory = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = entry)
            server.enqueue(MockResponse().setResponseCode(307))
            assertFalse(failure(factory, entry, MediaRedirectStop.MISSING_LOCATION).hasLocation)
            server.enqueue(redirect(307, "http://[invalid"))
            assertTrue(failure(factory, entry, MediaRedirectStop.INVALID_LOCATION).hasLocation)
            server.enqueue(redirect(307, "/next"))
            server.enqueue(redirect(308, "/entry"))
            assertEquals(1, failure(factory, entry, MediaRedirectStop.LOOP).followedHops)
            assertEquals(4, server.requestCount)
        }
    }

    @Test(timeout = 15_000)
    fun `redirect limit is independent of the server choosing a new URL at each step`() {
        server().use { server ->
            val entry = server.url("/entry").toString()
            repeat(9) { server.enqueue(redirect(307, "/next-$it")) }
            val factory = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = entry)
            assertEquals(8, failure(factory, entry, MediaRedirectStop.LIMIT).followedHops)
            assertEquals(9, server.requestCount)
        }
    }

    @Test(timeout = 15_000)
    fun `cancel interrupts a request waiting at the redirected destination`() {
        val tls = TlsFixture()
        server().use { http -> tls.server().use { https ->
            val entry = http.url("/entry").toString()
            http.enqueue(redirect(307, https.url("/waiting").newBuilder().host("127.0.0.1").toString()))
            https.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val client = PlayerPlaybackNetworking.createHttpClient(sourceUrl = entry, baseClient = tls.client())
            val call = client.newCall(Request.Builder().url(entry).build())
            val executor = Executors.newSingleThreadExecutor()
            try {
                val task = executor.submit<IOException?> { runCatching { call.execute().close() }.exceptionOrNull() as? IOException }
                assertNotNull(https.takeRequest(4, SECONDS))
                call.cancel()
                assertNotNull(task.get(3, SECONDS))
                assertEquals(1, https.requestCount)
            } finally {
                call.cancel()
                executor.shutdownNow()
            }
        } }
    }

    @Test fun `transient network errors are still retryable`() {
        val ex = SocketTimeoutException("fixture timeout")
        val url = "http://fixture.invalid/media"
        assertEquals(750L, PlayerLoadErrorHandlingPolicy().getRetryDelayMsFor(loadError(url, ex)))
        assertTrue(isRetryablePlaybackError(PlaybackException("fixture", ex, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)))
    }

    @Test fun `a remembered link never gives its entry credentials to a redirected origin`() {
        val entry = "http://fixture.invalid/video"
        assertEquals(entry, redirectResumeUrl(entry, "https://fixture.invalid/video"))
        assertEquals(entry, redirectResumeUrl(entry, "http://fixture.invalid:81/video"))
        assertEquals("http://fixture.invalid/alternate", redirectResumeUrl(entry, "http://fixture.invalid/alternate"))
    }

    @Test(timeout = 20000)
    fun addonLookupUsesOnlyPersistentConsentAcrossUpgradeAndDowngrade() = runBlocking {
        val tls = TlsFixture()
        PlaybackHttpModeFixture().use { settings ->
            for (mode in PlaybackHttpMode.entries) {
                settings.save(mode)
                server().use { start -> tls.server().use { middle -> server().use { end ->
                    start.enqueue(redirect(307, middle.url("/tls").newBuilder().host("127.0.0.1").toString()))
                    middle.enqueue(redirect(308, end.url("/stream").toString()))
                    end.enqueue(MockResponse().setBody("""{"streams":[]}"""))
                    val retrofit = retrofit2.Retrofit.Builder().baseUrl(start.url("/"))
                        .addConverterFactory(retrofit2.converter.moshi.MoshiConverterFactory.create()).build()
                    val api = createPlaybackAddonApi(retrofit, tls.client())
                    val result = runCatching {
                        api.getStreamsForPlayback(start.url("/lookup").toString(), settings.preferences)
                    }
                    assertEquals(1, start.requestCount)
                    assertEquals(1, middle.requestCount)
                    if (mode == PlaybackHttpMode.ALLOW) {
                        assertEquals(end.url("/stream"), result.getOrThrow().raw().request.url)
                        assertEquals(1, end.requestCount)
                    } else {
                        assertEquals(MediaRedirectStop.DOWNGRADE, (result.exceptionOrNull() as MediaRedirectFailure).reason)
                        assertEquals(0, end.requestCount)
                    }
                } } }
            }
        }
    }

    private fun failure(factory: DataSource.Factory, url: String, reason: MediaRedirectStop): MediaRedirectFailure {
        val error = assertThrows(IOException::class.java) { read(factory, url) }
        val redirect = requireNotNull(error.findCause<MediaRedirectFailure>()) {
            generateSequence<Throwable>(error) { it.cause }.joinToString(" → ") { it.javaClass.simpleName }
        }
        assertEquals(reason, redirect.reason)
        assertEquals(C.TIME_UNSET, PlayerLoadErrorHandlingPolicy().getRetryDelayMsFor(loadError(url, error)))
        assertFalse(isRetryablePlaybackError(PlaybackException("fixture", error, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)))
        return redirect
    }

    private fun loadError(url: String, cause: IOException): LoadErrorInfo = LoadErrorInfo(
        LoadEventInfo(0L, DataSpec.Builder().setUri(Uri.parse(url)).build(), 0L), MediaLoadData(C.DATA_TYPE_MEDIA), cause, 1,
    )

    private fun redirect(status: Int, location: String) = MockResponse().setResponseCode(status).setHeader("Location", location)

    private fun read(factory: DataSource.Factory, url: String, position: Long = 0, length: Long = -1): Pair<ByteArray, String> {
        val source = factory.createDataSource()
        val spec = DataSpec.Builder().setUri(Uri.parse(url)).setPosition(position).setLength(length).build()
        return try {
            source.open(spec)
            val bytes = object : java.io.InputStream() {
                override fun read(): Int = error("Use the buffered read")
                override fun read(b: ByteArray, off: Int, len: Int): Int = source.read(b, off, len)
            }.readBytes()
            bytes to source.uri.toString()
        } finally {
            source.close()
        }
    }

    private fun server() = MockWebServer().apply { start(InetAddress.getByName("127.0.0.1"), 0) }

    internal class TlsFixture {
        private val password = "changeit".toCharArray()
        private val keys = KeyStore.getInstance("PKCS12").apply {
            requireNotNull(TlsFixture::class.java.getResourceAsStream("/subtitle-redirect-test.p12"))
                .use { load(it, password) }
        }
        private val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(keys) }
            .trustManagers.filterIsInstance<X509TrustManager>().single()
        private val serverSsl = SSLContext.getInstance("TLS").apply {
            val manager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, password) }
            init(manager.keyManagers, null, null)
        }

        fun server() = MockWebServer().apply {
            useHttps(serverSsl.socketFactory, false)
            start(InetAddress.getByName("127.0.0.1"), 0)
        }

        fun client(): OkHttpClient {
            val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
            return PlayerPlaybackNetworking.playbackHttpClient.newBuilder().sslSocketFactory(ssl.socketFactory, trust).build()
        }
    }
}
