package com.nuvio.tv.data.repository

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import com.nuvio.tv.core.debrid.DebridStreamPresentation
import com.nuvio.tv.core.debrid.LocalDebridAvailabilityService
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.plugin.PluginManager
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.streams.*
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.core.usenet.BuiltInUsenetService
import com.nuvio.tv.core.usenet.BuiltInUsenetResult
import com.nuvio.tv.core.usenet.UsenetProvider
import com.nuvio.tv.core.usenet.UsenetIndexer
import com.nuvio.tv.core.usenet.UsenetSort
import com.nuvio.tv.core.usenet.UsenetSourceConfiguration
import com.nuvio.tv.core.usenet.UsenetSourceSettings
import com.nuvio.tv.core.usenet.NewznabProtocol
import com.nuvio.tv.core.usenet.UsenetRelease
import com.nuvio.tv.data.mediaserver.ServerStreamSource
import com.nuvio.tv.data.local.DebridSettingsDataStore
import com.nuvio.tv.data.local.DeviceLocalPlayerPreferences
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpModeFixture
import com.nuvio.tv.data.local.PlaybackHttpModePreference
import com.nuvio.tv.data.local.PlaybackHttpModeState
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import com.nuvio.tv.data.remote.api.AddonApi
import com.nuvio.tv.data.remote.api.PlaybackAddonStreams
import com.nuvio.tv.data.remote.dto.StreamDto
import com.nuvio.tv.data.remote.dto.StreamResponseDto
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.AddonResource
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.DebridSettings
import com.nuvio.tv.domain.model.LocalScraperResult
import com.nuvio.tv.domain.model.pluginBingeGroup
import com.nuvio.tv.domain.model.PluginRepository
import com.nuvio.tv.domain.model.RepositoryType
import com.nuvio.tv.domain.model.ScraperInfo
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.RejectedAddonSource
import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import com.nuvio.tv.ui.screens.player.CachedSourceIdentity
import com.nuvio.tv.ui.screens.player.PlaybackLoadFailures
import com.nuvio.tv.ui.screens.player.PlayerLoadErrorHandlingPolicy
import com.nuvio.tv.ui.screens.player.PlayerPlaybackNetworking
import com.nuvio.tv.ui.screens.player.RejectedMediaResource
import com.nuvio.tv.ui.screens.player.SourceRenewalBudget
import com.nuvio.tv.ui.screens.player.renewEquivalentPlaybackSource
import com.nuvio.tv.ui.screens.stream.ManualStreamFilters
import com.nuvio.tv.ui.screens.stream.ManualStreamSelection
import com.nuvio.tv.ui.screens.player.PlaybackRedirectTest
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

class StreamRepositoryPluginIsolationTest {
    @Test(timeout = 15_000)
    fun `a targeted renewal cancels the old addon body and keeps the shared search current`() = runBlocking {
        PlaybackHttpModeFixture().use { settings ->
            settings.save(PlaybackHttpMode.ALLOW)
            MockWebServer().use { server ->
                val staleBody = CompletableDeferred<Unit>()
                val staleClosed = CompletableDeferred<Unit>()
                val fresh = java.util.concurrent.atomic.AtomicBoolean(false)
                server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                    override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                        val target = request.path.orEmpty().startsWith("/target/")
                        if (target && !fresh.get()) {
                            return MockResponse().setHeader("Content-Type", "application/json")
                                .setBody(" ".repeat(4096)).throttleBody(1, 1, java.util.concurrent.TimeUnit.SECONDS)
                        }
                        val name = if (target) "New source" else "Other"
                        return MockResponse().setHeader("Content-Type", "application/json").setHeader("Cache-Control", "no-store")
                            .setBody("""{"streams":[{"name":"$name","url":"https://fixture.invalid/${if (target) "b" else "other"}"}]}""")
                    }
                }
                val client = OkHttpClient.Builder().eventListener(object : okhttp3.EventListener() {
                    override fun responseHeadersEnd(call: okhttp3.Call, response: okhttp3.Response) {
                        if (call.request().url.encodedPath.startsWith("/target/") && !fresh.get()) staleBody.complete(Unit)
                    }
                    override fun callFailed(call: okhttp3.Call, ioe: java.io.IOException) {
                        if (call.request().url.encodedPath.startsWith("/target/")) staleClosed.complete(Unit)
                    }
                }).build()
                val lookup = PlaybackAddonStreams(
                    Retrofit.Builder().baseUrl(server.url("/")).addConverterFactory(MoshiConverterFactory.create()).build(),
                    client, mockk<DeviceLocalPlayerPreferences> { every { playbackHttpMode } returns settings.preferences },
                )
                val target = compatibleAddon().copy(baseUrl = server.url("/target").toString(), displayName = "Target")
                val other = target.copy(id = "other", baseUrl = server.url("/other").toString(), displayName = "Other")
                val repository = newHarness(emptyList(), addons = listOf(target, other), suppliedPlaybackAddonStreams = lookup).repository
                val waiting = async { repository.getStreamsFromAllAddons("movie", "tt7", null, null).toList() }
                withTimeout(5_000) { staleBody.await() }
                fresh.set(true)
                val renewed = repository.renewRejectedSource(RejectedAddonSource(1, "movie", "tt7", null, null,
                    "Target", null, "https://fixture.invalid/a"))
                val completed = withTimeout(3_000) { staleClosed.await(); waiting.await().last() }
                assertEquals("https://fixture.invalid/b", renewed.streams.single().url)
                assertEquals(setOf("New source", "Other"),
                    (completed as NetworkResult.Success).data.flatMap { it.streams }.map { it.name }.toSet())
                val cached = repository.getStreamsFromAllAddons("movie", "tt7", null, null).toList().last()
                assertEquals(setOf("New source", "Other"), (cached as NetworkResult.Success).data.flatMap { it.streams }.map { it.name }.toSet())
                assertEquals(3, server.requestCount)
            }
        }
    }

    @Test(timeout = 15_000)
    fun `leaving the last search consumer cancels its in progress response body`() = runBlocking {
        PlaybackHttpModeFixture().use { settings ->
            settings.save(PlaybackHttpMode.ALLOW)
            MockWebServer().use { server ->
                val headers = CompletableDeferred<Unit>()
                val cancelled = CompletableDeferred<Unit>()
                val finished = CompletableDeferred<Unit>()
                val client = OkHttpClient.Builder().eventListener(object : okhttp3.EventListener() {
                    override fun responseHeadersEnd(call: okhttp3.Call, response: okhttp3.Response) { headers.complete(Unit) }
                    override fun canceled(call: okhttp3.Call) { cancelled.complete(Unit) }
                    override fun callFailed(call: okhttp3.Call, ioe: java.io.IOException) { finished.complete(Unit) }
                }).build()
                val lookup = PlaybackAddonStreams(
                    Retrofit.Builder().baseUrl(server.url("/")).addConverterFactory(MoshiConverterFactory.create()).build(),
                    client, mockk<DeviceLocalPlayerPreferences> { every { playbackHttpMode } returns settings.preferences },
                )
                val addon = compatibleAddon().copy(baseUrl = server.url("/addon").toString())
                val repository = newHarness(emptyList(), addons = listOf(addon), suppliedPlaybackAddonStreams = lookup).repository
                server.enqueue(MockResponse().setHeader("Content-Type", "application/json")
                    .setBody(" ".repeat(16_384)).throttleBody(1, 1, java.util.concurrent.TimeUnit.SECONDS))
                val old = async { repository.getStreamsFromAllAddons("movie", "tt7", null, null).toList() }
                withTimeout(5_000) { headers.await() }
                old.cancelAndJoin()
                withTimeout(2_000) { cancelled.await(); finished.await() }
                assertEquals(1, server.requestCount)
            }
        }
    }

    @Test(timeout = 15_000)
    fun `switching profiles closes an old episode lookup before accepting the new profile results`() = runBlocking {
        PlaybackHttpModeFixture().use { settings ->
            settings.save(PlaybackHttpMode.ALLOW)
            MockWebServer().use { server ->
                val profile = MutableStateFlow(1)
                val receivedOldHeaders = CompletableDeferred<Unit>()
                val oldCallClosed = CompletableDeferred<Unit>()
                val client = OkHttpClient.Builder().eventListener(object : okhttp3.EventListener() {
                    override fun responseHeadersEnd(call: okhttp3.Call, response: okhttp3.Response) {
                        if (call.request().url.encodedPath.contains("tt7")) receivedOldHeaders.complete(Unit)
                    }
                    override fun callFailed(call: okhttp3.Call, ioe: java.io.IOException) { oldCallClosed.complete(Unit) }
                }).build()
                val lookup = PlaybackAddonStreams(
                    Retrofit.Builder().baseUrl(server.url("/")).addConverterFactory(MoshiConverterFactory.create()).build(),
                    client, mockk<DeviceLocalPlayerPreferences> { every { playbackHttpMode } returns settings.preferences },
                )
                val addon = compatibleAddon().copy(baseUrl = server.url("/addon").toString())
                val repository = newHarness(emptyList(), addons = listOf(addon), suppliedPlaybackAddonStreams = lookup,
                    activeProfile = profile).repository
                server.enqueue(MockResponse().setHeader("Content-Type", "application/json")
                    .setBody(" ".repeat(4096)).throttleBody(1, 1, java.util.concurrent.TimeUnit.SECONDS))
                server.enqueue(MockResponse().setHeader("Content-Type", "application/json")
                    .setBody("""{"streams":[{"name":"New episode","url":"https://fixture.invalid/new"}]}"""))
                val old = async { repository.getStreamsFromAllAddons("movie", "tt7", 1, 1).toList() }
                withTimeout(4_000) { receivedOldHeaders.await() }
                profile.value = 2
                val new = repository.getStreamsFromAllAddons("movie", "tt8", 1, 2).toList().last()
                withTimeout(3_000) { oldCallClosed.await() }
                assertTrue(old.await().none { it is NetworkResult.Success })
                assertEquals("New episode", (new as NetworkResult.Success).data.single().streams.single().name)
                assertEquals(2, server.requestCount)
            }
        }
    }

    @Test(timeout = 15_000)
    fun `changing policy cancels the forced transport and rate limiting sends no hidden retry`() = runBlocking {
        PlaybackHttpModeFixture().use { settings ->
            settings.save(PlaybackHttpMode.ALLOW)
            MockWebServer().use { server ->
                val aborted = CompletableDeferred<Unit>()
                val client = OkHttpClient.Builder().eventListener(object : okhttp3.EventListener() {
                    override fun canceled(call: okhttp3.Call) { aborted.complete(Unit) }
                }).build()
                val lookup = PlaybackAddonStreams(
                    Retrofit.Builder().baseUrl(server.url("/")).addConverterFactory(MoshiConverterFactory.create()).build(),
                    client, mockk<DeviceLocalPlayerPreferences> { every { playbackHttpMode } returns settings.preferences },
                )
                val addon = compatibleAddon().copy(baseUrl = server.url("/").toString())
                val repository = newHarness(emptyList(), addons = listOf(addon), suppliedPlaybackAddonStreams = lookup).repository
                val rejected = RejectedAddonSource(1, "movie", "tt7", null, null, addon.displayName, null,
                    "https://fixture.example/previous")
                server.enqueue(MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.NO_RESPONSE))
                val old = async { repository.renewRejectedSource(rejected) }
                val start = withContext(kotlinx.coroutines.Dispatchers.IO) { server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS) }
                assertEquals("max-age=0", start?.getHeader("Cache-Control"))
                settings.save(PlaybackHttpMode.BLOCK)
                withTimeout(5_000) { aborted.await() }
                settings.save(PlaybackHttpMode.ALLOW)
                assertNull(old.await().httpStatus)
                server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "12"))
                val limited = repository.renewRejectedSource(rejected)
                assertEquals(429, limited.httpStatus)
                assertEquals(12_000L, limited.retryAfterMs)

                val repeated = repository.renewRejectedSource(rejected)
                assertEquals(429, repeated.httpStatus)
                assertTrue((repeated.retryAfterMs ?: 0L) in 1L..12_000L)
                assertEquals(2, server.requestCount)

                MockWebServer().use { independent ->
                    val otherAddon = addon.copy(baseUrl = independent.url("/").toString())
                    val other = newHarness(emptyList(), addons = listOf(otherAddon), suppliedPlaybackAddonStreams = lookup).repository
                    independent.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "12"))
                    val unavailable = other.renewRejectedSource(rejected)
                    assertEquals(503, unavailable.httpStatus)
                    assertEquals(12_000L, unavailable.retryAfterMs)
                    assertEquals(1, independent.requestCount)
                    assertEquals(2, server.requestCount)
                }
            }
        }
    }

    @Test(timeout = 25_000)
    fun `a live playlist 404 renews only its add-on and reopening uses the refreshed link`() = runBlocking {
        PlaybackHttpModeFixture().use { settings ->
            settings.save(PlaybackHttpMode.ALLOW)
            val tls = PlaybackRedirectTest.TlsFixture()
            tls.server().use { secure -> MockWebServer().use { edge ->
                val endpoints = ('a'..'c').map { edge.url("/channel/$it.m3u8?sig=fixture%2B$it").toString() }
                val source = secure.url("/addon?fixture=opaque%2B1").newBuilder().host("127.0.0.1").build()
                val relay = edge.url("/resolver")
                val requests = java.util.concurrent.ConcurrentLinkedQueue<okhttp3.mockwebserver.RecordedRequest>()
                val rendition = java.util.concurrent.atomic.AtomicInteger(0)
                val unavailable = java.util.concurrent.atomic.AtomicInteger(-1)
                val activeExchanges = java.util.concurrent.atomic.AtomicInteger()
                val peakExchanges = java.util.concurrent.atomic.AtomicInteger()
                val openingBatch = java.util.concurrent.CountDownLatch(2)
                val measuredClient = tls.client().newBuilder().addNetworkInterceptor { chain ->
                    val active = activeExchanges.incrementAndGet()
                    peakExchanges.accumulateAndGet(active, ::maxOf)
                    try {
                        val path = chain.request().url.encodedPath
                        if (rendition.get() == 0 && (path.startsWith("/addon/stream/") || path.startsWith("/other/stream/"))) {
                            openingBatch.countDown()
                            assertTrue(openingBatch.await(5, java.util.concurrent.TimeUnit.SECONDS))
                        }
                        chain.proceed(chain.request())
                    } finally { activeExchanges.decrementAndGet() }
                }.build()
                val directory = Files.createTempDirectory("renewed-link-http").toFile()
                try {
                    Cache(directory, 1024 * 1024).use { cache ->
                        secure.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                                requests += request
                                return MockResponse().setResponseCode(307).setHeader("Cache-Control", "max-age=600")
                                    .setHeader("Location", relay)
                            }
                        }
                        edge.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                                requests += request
                                return when {
                                    request.path == "/resolver" -> MockResponse().setHeader("Cache-Control", "max-age=600")
                                        .setHeader("ETag", "\"${rendition.get()}\"").setHeader("Content-Type", "application/json")
                                        .setBody("""{"streams":[{"name":"Channel","url":"${endpoints[rendition.get()]}"}]}""")
                                    request.path?.startsWith("/other/") == true -> MockResponse().setHeader("Cache-Control", "no-store")
                                        .setHeader("Content-Type", "application/json")
                                        .setBody("""{"streams":[{"name":"Other","url":"https://fixture.example/other.m3u8"}]}""")
                                    unavailable.get() != -1 && request.path?.contains("/${'a' + unavailable.get()}.m3u8") == true ->
                                        MockResponse().setResponseCode(404)
                                    else -> MockResponse().setHeader("Content-Type", "application/x-mpegurl")
                                        .setBody("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXT-X-MEDIA-SEQUENCE:9\n#EXTINF:4,\npart.ts\n")
                                }
                            }
                        }
                        val lookup = PlaybackAddonStreams(
                            Retrofit.Builder().baseUrl(secure.url("/")).addConverterFactory(MoshiConverterFactory.create()).build(),
                            measuredClient.newBuilder().cache(cache).build(),
                            mockk<DeviceLocalPlayerPreferences> { every { playbackHttpMode } returns settings.preferences },
                        )
                        val addon = compatibleAddon().copy(baseUrl = source.toString())
                        val other = addon.copy(id = "other", baseUrl = edge.url("/other").toString())
                        // Same display name is deliberate. The installed source key must target the correct instance.
                        val repository = newHarness(emptyList(), addons = listOf(addon, other),
                            suppliedPlaybackAddonStreams = lookup).repository
                        suspend fun selected() = (repository.getStreamsFromAllAddons("movie", "tt7", null, null)
                            .toList().last() as NetworkResult.Success).data.flatMap { it.streams }.single { it.name == "Channel" }
                        fun uri(address: String) = mockk<Uri>(relaxed = true) { every { this@mockk.toString() } returns address }
                        val loadFailures = PlaybackLoadFailures()
                        val policy = PlayerLoadErrorHandlingPolicy(loadFailures)
                        val budget = SourceRenewalBudget()
                        fun load(url: String): ByteArray {
                            val factory = PlayerPlaybackNetworking.createHttpDataSourceFactory(sourceUrl = url,
                                baseClient = measuredClient, httpAccess = MediaHttpAccess(MediaHttpPermit()))
                            val data = factory.createDataSource()
                            val spec = DataSpec.Builder().setUri(uri(url)).build()
                            return try {
                                data.open(spec)
                                androidx.media3.datasource.DataSourceUtil.readToEnd(data)
                            } finally { data.close() }
                        }
                        var playing = selected()
                        assertEquals(endpoints[0], playing.url)
                        repeat(2) { incident ->
                            val link = playing.url!!
                            val playlist = HlsPlaylistParser().parse(uri(link), load(link).inputStream()) as HlsMediaPlaylist
                            assertEquals(9L, playlist.mediaSequence)
                            unavailable.set(incident)
                            val http404 = assertThrows(InvalidResponseCodeException::class.java) { load(link) }
                            val data = LoadErrorInfo(LoadEventInfo(0L, http404.dataSpec, 0L),
                                MediaLoadData(C.DATA_TYPE_MANIFEST), http404, 1)
                            assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(data))
                            assertEquals(RejectedMediaResource.MANIFEST, loadFailures.classify(http404, link, adaptive = true))
                            assertTrue(budget.reserve(manual = false, now = incident.toLong()))
                            rendition.incrementAndGet()
                            val rejected = RejectedAddonSource(1, "movie", "tt7", null, null, playing.addonName,
                                playing.addonSourceKey, link)
                            val renewed = renewEquivalentPlaybackSource(repository, rejected,
                                CachedSourceIdentity(playing.addonName, playing.name, null, null, null,
                                    addonKey = playing.addonSourceKey)) { it }
                            assertEquals(endpoints[incident + 1], renewed.replacement?.url)
                            assertFalse(budget.reserve(manual = false, now = incident.toLong()))
                            val cached = repository.getCachedStreamsFromAllAddons("movie", "tt7", null, null)
                                .orEmpty().flatMap { it.streams }
                            assertEquals(renewed.replacement?.url, cached.singleOrNull { it.name == "Channel" }?.url)
                            assertTrue(cached.any { it.name == "Other" })
                            playing = selected()
                            assertEquals(renewed.replacement?.url, playing.url)
                            val mark = budget.progressMark(0)
                            budget.observeStableProgress(mark, 5_000)
                        }
                        assertEquals(endpoints[2], playing.url)
                        assertEquals(3, requests.count { it.path?.startsWith("/addon/stream/") == true })
                        assertEquals(1, requests.count { it.path?.startsWith("/other/stream/") == true })
                        assertEquals(3, requests.count { it.path == "/resolver" })
                        assertEquals(4, requests.count { it.path?.startsWith("/channel/") == true })
                        val refreshHeaders = requests.filter { it.path == "/resolver" || it.path?.startsWith("/addon/stream/") == true }
                            .map { (if (it.path == "/resolver") "relay" else "origin") to it.getHeader("Cache-Control") }
                        assertEquals(refreshHeaders.toString(), 4, refreshHeaders.count { it.second == "max-age=0" })
                        assertTrue(requests.filter { it.path?.startsWith("/addon/stream/") == true }
                            .all { it.path?.endsWith("?fixture=opaque%2B1") == true })
                        assertEquals(11, requests.size)
                        assertEquals(2, peakExchanges.get())
                        assertEquals(0, activeExchanges.get())
                    }
                } finally { directory.deleteRecursively() }
            } }
        }
    }
    @Test(timeout = 15_000)
    fun `forced source search revalidates a fresh HTTP cache entry`() = runBlocking {
        PlaybackHttpModeFixture().use { settings ->
            MockWebServer().use { server ->
                val directory = Files.createTempDirectory("source-http-cache").toFile()
                try {
                    Cache(directory, 1024 * 1024).use { cache ->
                        val endpoint = server.url("/")
                        val lookup = PlaybackAddonStreams(
                            Retrofit.Builder().baseUrl(endpoint).addConverterFactory(MoshiConverterFactory.create()).build(),
                            OkHttpClient.Builder().cache(cache).build(),
                            mockk<DeviceLocalPlayerPreferences> { every { playbackHttpMode } returns settings.preferences },
                        )
                        val addon = compatibleAddon().copy(baseUrl = endpoint.toString())
                        fun repository() = newHarness(emptyList(), addons = listOf(addon), suppliedPlaybackAddonStreams = lookup).repository
                        val repo = repository()
                        suspend fun url(repository: StreamRepositoryImpl, refresh: Boolean = false): String? =
                            (repository.getStreamsFromAllAddons("movie", "tt7", null, null, forceRefresh = refresh)
                                .toList().last() as NetworkResult.Success).data.single().streams.single().url
                        fun response(link: String, etag: String) = MockResponse()
                            .setHeader("Cache-Control", "max-age=600").setHeader("ETag", etag)
                            .setHeader("Content-Type", "application/json")
                            .setBody("""{"streams":[{"name":"Fixture","url":"$link"}]}""")
                        val first = "https://stream.example/a.m3u8"
                        val next = "https://stream.example/b.m3u8"
                        server.enqueue(response(first, "\"a\""))
                        assertEquals(first, url(repo))
                        assertEquals(first, url(repository()))
                        assertEquals(1, server.requestCount)
                        val localInputs = repo.getCachedStreamsFromAllAddons("movie", "tt7", null, null)!!.flatMap { it.streams }
                        val filters = ManualStreamFilters()
                        val beforeFilters = server.requestCount
                        listOf(ManualStreamSelection("pt"), ManualStreamSelection(height = 2160), ManualStreamSelection()).forEach {
                            filters.project(localInputs, null, it)
                        }
                        assertEquals(beforeFilters, server.requestCount)
                        server.enqueue(response(next, "\"b\""))
                        assertEquals(next, url(repo, refresh = true))
                        assertEquals(2, server.requestCount)
                        server.enqueue(MockResponse().setResponseCode(304).setHeader("Cache-Control", "max-age=600"))
                        assertEquals(next, url(repo, refresh = true))
                        assertEquals(3, server.requestCount)
                        val requests = List(3) { server.takeRequest(2, java.util.concurrent.TimeUnit.SECONDS)!! }
                        assertNull(requests[0].getHeader("If-None-Match"))
                        assertEquals("\"a\"", requests[1].getHeader("If-None-Match"))
                        assertEquals("\"b\"", requests[2].getHeader("If-None-Match"))
                    }
                } finally {
                    directory.deleteRecursively()
                }
            }
        }
    }

    @Test(timeout = 15_000)
    fun `an in-flight ALLOW search cannot publish after BLOCK then a new ALLOW`() = runBlocking {
        PlaybackHttpModeFixture().use { settings ->
            settings.save(PlaybackHttpMode.ALLOW)
            val previous = settings.preferences.awaitPolicy()
            val startedOld = CompletableDeferred<Unit>()
            val cancelledOld = CompletableDeferred<Unit>()
            val finishOld = CompletableDeferred<Unit>()
            val lookup = mockk<PlaybackAddonStreams> {
                every { httpMode } returns settings.preferences
                coEvery { getStreams(any(), any(), any()) } coAnswers {
                    val policy = secondArg<PlaybackHttpPolicy>()
                    val result = if (policy === previous) {
                        startedOld.complete(Unit)
                        try {
                            awaitCancellation()
                        } catch (_: kotlinx.coroutines.CancellationException) {
                            cancelledOld.complete(Unit)
                            withContext(NonCancellable) { finishOld.await() }
                        }
                        "Obsolete"
                    } else {
                        assertEquals(PlaybackHttpMode.ALLOW, policy.mode)
                        assertTrue(policy === settings.preferences.state.value.policy)
                        "Current"
                    }
                    Response.success(StreamResponseDto(streams = listOf(
                        StreamDto(name = result, url = "https://stream.example/video.m3u8")
                    )))
                }
            }
            val repository = newHarness(emptyList(), suppliedPlaybackAddonStreams = lookup).repository
            fun search() = repository.getStreamsFromAllAddons("movie", "tt7", null, null)
            fun results(items: List<NetworkResult<List<AddonStreams>>>) = items.filterIsInstance<NetworkResult.Success<List<AddonStreams>>>()
                .flatMap { result -> result.data.flatMap { it.streams }.map { it.name } }
            val active = async { results(search().toList()) }
            try {
                withTimeout(5_000) { startedOld.await() }
                settings.save(PlaybackHttpMode.BLOCK)
                withTimeout(5_000) { cancelledOld.await() }
                assertNull(repository.getCachedStreamsFromAllAddons("movie", "tt7", null, null))
                settings.save(PlaybackHttpMode.ALLOW)
                assertEquals(setOf("Current"), results(search().toList()).toSet())
                finishOld.complete(Unit)
                assertEquals(setOf("Current"), active.await().toSet())
                assertEquals("Current", repository.getCachedStreamsFromAllAddons("movie", "tt7", null, null)
                    ?.single()?.streams?.single()?.name)
                coVerify(exactly = 2) { lookup.getStreams(any(), any(), any()) }
            } finally {
                finishOld.complete(Unit)
                active.cancel()
            }
        }
    }

    @Test(timeout = 15_000)
    fun `saving ALLOW invalidates partial search results before their TTL`() = runBlocking {
        PlaybackHttpModeFixture().use { settings ->
            val tls = PlaybackRedirectTest.TlsFixture()
            tls.server().use { secure -> MockWebServer().use { clear ->
                val endpoint = secure.url("/").newBuilder().host("127.0.0.1").build()
                val redirect = MockResponse().setResponseCode(307).setHeader("Location", clear.url("/upstream"))
                val streams = MockResponse().setHeader("Content-Type", "application/json")
                    .setBody("""{"streams":[{"name":"Fixture","url":"https://stream.example/video.m3u8"}]}""")
                val addon = compatibleAddon()
                val lookup = PlaybackAddonStreams(
                    Retrofit.Builder().baseUrl(endpoint).addConverterFactory(MoshiConverterFactory.create()).build(),
                    tls.client(), mockk<DeviceLocalPlayerPreferences> { every { playbackHttpMode } returns settings.preferences },
                )
                val repository = newHarness(emptyList(), addons = listOf(
                    addon.copy(id = "a", name = "Downgrade", displayName = "Downgrade", baseUrl = endpoint.toString()),
                    addon.copy(id = "b", name = "Available", displayName = "Available", baseUrl = clear.url("/b").toString()),
                ), suppliedPlaybackAddonStreams = lookup).repository
                secure.enqueue(redirect)
                clear.enqueue(streams)
                suspend fun groups() = ((repository.getStreamsFromAllAddons("movie", "tt7", null, null)
                    .toList().last() as NetworkResult.Success).data).map { it.addonName }.toSet()
                assertEquals(setOf("Available"), groups())
                assertEquals(setOf("Available"), repository.getCachedStreamsFromAllAddons("movie", "tt7", null, null)
                    ?.map { it.addonName }?.toSet())
                assertEquals(1, clear.requestCount)
                settings.save(PlaybackHttpMode.ALLOW)
                assertNull(repository.getCachedStreamsFromAllAddons("movie", "tt7", null, null))
                secure.enqueue(redirect)
                repeat(2) { clear.enqueue(streams) }
                assertEquals(setOf("Available", "Downgrade"), groups())
                assertEquals(2, secure.requestCount)
                assertEquals(3, clear.requestCount)
            } }
        }
    }

    @Test
    fun `addon results arrive while plugin TMDB lookup is pending`() = runBlocking {
        val harness = newHarness(listOf(compatibleScraper()))
        val tmdbResult = CompletableDeferred<String?>()
        coEvery { harness.tmdbService.ensureTmdbId("tt1341338", "movie") } coAnswers {
            tmdbResult.await()
        }

        val result = withTimeout(1_000) {
            harness.repository.getStreamsFromAllAddons(
                type = "movie",
                videoId = "tt1341338",
                season = null,
                episode = null
            ).first { it is NetworkResult.Success }
        }

        val groups = (result as NetworkResult.Success).data
        assertEquals(listOf("Fast Addon"), groups.map { it.addonName })
        assertEquals(1, groups.single().streams.size)
        assertTrue(tmdbResult.isActive)
        coVerify(exactly = 1) { harness.playbackAddonStreams.getStreams(any(), any(), any()) }
        tmdbResult.complete(null)
        Unit
    }

    @Test
    fun `TMDB lookup is skipped when no compatible plugin is enabled`() = runTest {
        val harness = newHarness(emptyList())

        val results = harness.repository.getStreamsFromAllAddons(
            type = "movie",
            videoId = "tt1341338",
            season = null,
            episode = null
        ).toList()

        assertTrue(results.last() is NetworkResult.Success)
        coVerify(exactly = 0) { harness.tmdbService.ensureTmdbId(any(), any()) }
        coVerify(exactly = 1) { harness.playbackAddonStreams.getStreams(any(), any(), any()) }
    }

    /**
     * The stream path must read addon display info from the installed [Addon] it was given, not
     * refetch the manifest. fetchAddon is deliberately left stubbed on the harness so this asserts
     * the call is available and still not made, rather than merely un-stubbed.
     */
    @Test
    fun `stream lookup issues no manifest request`() = runTest {
        val harness = newHarness(emptyList())

        val results = harness.repository.getStreamsFromAllAddons(
            type = "movie",
            videoId = "tt1341338",
            season = null,
            episode = null
        ).toList()

        val success = results.last() as NetworkResult.Success
        assertEquals(listOf("Fast Addon"), success.data.map { it.addonName })
        // Pins the URL too: the regression is not merely "one call happened", it is that the
        // stream request is the only request, built from the addon's own baseUrl.
        coVerify(exactly = 1) { harness.playbackAddonStreams.getStreams("https://addon.example/stream/movie/tt1341338.json", any(), any()) }
        coVerify(exactly = 0) { harness.addonRepository.fetchAddon(any()) }
    }

    @Test
    fun `streams carry the installed addon name and logo`() = runTest {
        val harness = newHarness(emptyList())

        val results = harness.repository.getStreamsFromAllAddons(
            type = "movie",
            videoId = "tt1341338",
            season = null,
            episode = null
        ).toList()

        val success = results.last() as NetworkResult.Success
        val groups = success.data
        assertEquals(listOf("Fast Addon"), groups.map { it.addonName })
        assertEquals(listOf(ADDON_LOGO), groups.map { it.addonLogo })
        assertTrue(groups.single().streams.all { it.addonName == "Fast Addon" })
        assertTrue(groups.single().streams.all { it.addonLogo == ADDON_LOGO })
        coVerify(exactly = 0) { harness.addonRepository.fetchAddon(any()) }
    }

    @Test fun `built in and server sources complete without addons and replace sorted incremental results`() = runTest {
        val source = MutableStateFlow(UsenetSourceConfiguration(enabled = true,
            providers = listOf(UsenetProvider(name = "News", host = "news.test")),
            indexers = listOf(UsenetIndexer(name = "Indexer", apiUrl = "https://indexer.test/api"))))
        fun stream(title: String) = Stream(name = title, title = title, description = null,
            url = null, ytId = null, infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null,
            addonName = BuiltInUsenetService.GROUP_NAME, addonLogo = null, nzbUrl = "https://indexer.test/$title",
            servers = listOf("nntps://news.test:563/20"))
        val low = stream("720p")
        val high = stream("2160p")
        var searches = 0
        val results = flow {
            searches++
            emit(BuiltInUsenetResult(group = AddonStreams(BuiltInUsenetService.GROUP_NAME, null, listOf(low))))
            emit(BuiltInUsenetResult(group = AddonStreams(BuiltInUsenetService.GROUP_NAME, null, listOf(high))))
        }
        val serverStream = low.copy(addonName = "Server", url = "https://server.test/video", nzbUrl = null)
        val serverSource = ServerStreamSource("Server", preferred = false) {
            kotlinx.coroutines.yield()
            listOf(serverStream)
        }
        val harness = newHarness(emptyList(), source, results, emptyList(), listOf(serverSource))
        suspend fun load() = harness.repository.getStreamsFromAllAddons("movie", "tt123", null, null).toList()
        val last = (load().last() as NetworkResult.Success).data
        assertEquals(setOf(BuiltInUsenetService.GROUP_NAME, "Server"), last.map { it.addonName }.toSet())
        assertEquals(listOf(high), last.single { it.addonName == BuiltInUsenetService.GROUP_NAME }.streams)
        assertEquals(listOf(serverStream), last.single { it.addonName == "Server" }.streams)
        load()
        assertEquals(1, searches)
        source.value = source.value.copy(sort = UsenetSort.NEWEST)
        load()
        assertEquals(2, searches)
        coVerify(exactly = 0) { harness.playbackAddonStreams.getStreams(any(), any(), any()) }
    }

    @Test fun `failing built in search does not cancel addon results`() = runTest {
        val source = MutableStateFlow(UsenetSourceConfiguration(enabled = true,
            providers = listOf(UsenetProvider(name = "News", host = "news.test")),
            indexers = listOf(UsenetIndexer(name = "Indexer", apiUrl = "https://indexer.test/api"))))
        val harness = newHarness(emptyList(), source, flow { throw IllegalStateException("secret-api-key") })
        val success = harness.repository.getStreamsFromAllAddons("movie", "tt123", null, null).toList()
            .last() as NetworkResult.Success
        assertEquals(listOf("Fast Addon"), success.data.map { it.addonName })
    }

    @Test fun `changing native ranking preserves addon NZB and media server stream order`() = runTest {
        val custom = StreamRankingProfile(preferredLanguages = listOf("nl"), topPerBucket = 0,
            sort = listOf(StreamRankingSort(StreamRankingKey.LANGUAGE)), rules = listOf(
                StreamRankingRule("Native results only", action = StreamRankingAction.REQUIRE,
                    conditions = listOf(StreamRankingCondition(StreamRankingField.TITLE, StreamRankingOperator.CONTAINS, "Native")))))
        val source = MutableStateFlow(UsenetSourceConfiguration(enabled = true,
            providers = listOf(UsenetProvider(name = "News", host = "news.test")),
            indexers = listOf(UsenetIndexer(name = "Indexer", apiUrl = "https://indexer.test/api")),
            ranking = StreamRankingSettings(StreamRankingPreset.CUSTOM, custom)))
        val high = UsenetRelease("Native.2160p.BluRay.REMUX.English-FraMeSToR", "https://indexer.test/high")
        val low = UsenetRelease("Native.1080p.WEB-DL.Dutch-Other", "https://indexer.test/low")
        fun serverStream(title: String) = Stream(name = title, title = title, description = null,
            url = "https://server.test/$title", ytId = null, infoHash = null, fileIdx = null, externalUrl = null,
            behaviorHints = null, addonName = "Server", addonLogo = null)
        val serverStreams = listOf(serverStream("720p"), serverStream("2160p"))
        val nativeResults = flow {
            val streams = NewznabProtocol.arrange(listOf(high, low), source.value).map { release ->
                serverStream(release.title).copy(addonName = BuiltInUsenetService.GROUP_NAME, url = null, nzbUrl = release.nzbUrl)
            }
            emit(BuiltInUsenetResult(group = AddonStreams(BuiltInUsenetService.GROUP_NAME, null, streams)))
        }
        val harness = newHarness(emptyList(), source, nativeResults,
            serverSources = listOf(ServerStreamSource("Server", preferred = false) { serverStreams }))
        // Even addon-provided NZBs stay in the addon's order; only the native source is ranked.
        coEvery { harness.playbackAddonStreams.getStreams(any(), any(), any()) } returns Response.success(StreamResponseDto(streams = listOf(
            StreamDto(name = "Addon 720p", nzbUrl = "https://addon.test/low"),
            StreamDto(name = "Addon 2160p", nzbUrl = "https://addon.test/high"))))
        suspend fun load() = (harness.repository.getStreamsFromAllAddons("movie", "tt123", null, null)
            .toList().last() as NetworkResult.Success).data
        val before = load()
        assertEquals(listOf(low.title, high.title), before.single { it.addonName == BuiltInUsenetService.GROUP_NAME }.streams.map { it.title })
        source.value = source.value.copy(ranking = StreamRankingSettings(StreamRankingPreset.BEST_QUALITY))
        val after = load()
        assertEquals(listOf(high.title, low.title), after.single { it.addonName == BuiltInUsenetService.GROUP_NAME }.streams.map { it.title })
        for (groups in listOf(before, after)) {
            assertEquals(serverStreams, groups.single { it.addonName == "Server" }.streams)
            val addon = groups.single { it.addonName == "Fast Addon" }.streams
            assertEquals(listOf("Addon 720p", "Addon 2160p"), addon.map { it.name })
            assertEquals(listOf(0, 1), addon.map { it.responseIndex })
        }
        assertEquals(before.single { it.addonName == "Fast Addon" }, after.single { it.addonName == "Fast Addon" })
    }

    @Test
    fun `plugin continuation does not query addons`() = runTest {
        val scraper = compatibleScraper()
        val harness = newHarness(listOf(scraper))
        coEvery { harness.tmdbService.ensureTmdbId("tt1341338", "movie") } returns "123"
        every {
            harness.pluginManager.executeScrapersStreaming(
                "123",
                "movie",
                null,
                null,
                "local-plugin-plugin",
                true
            )
        } returns flowOf(
            scraper to listOf(
                LocalScraperResult(
                    title = "Episode",
                    url = "https://stream.example/ep.m3u8"
                )
            )
        )

        val results = harness.repository.getStreamsFromAllAddons(
            type = "movie",
            videoId = "tt1341338",
            season = null,
            episode = null,
            priorityBingeGroup = "local-plugin-plugin",
            preferredPluginOnly = true,
            continuePluginOnly = true
        ).toList()

        val groups = (results.last() as NetworkResult.Success).data
        assertEquals(listOf("Plugin"), groups.map { it.addonName })
        coVerify(exactly = 0) { harness.playbackAddonStreams.getStreams(any(), any(), any()) }
    }

    @Test
    fun `a binge group priority alone reuses the finished search`() = runTest {
        val harness = newHarness(emptyList())

        harness.repository.getStreamsFromAllAddons(
            type = "movie", videoId = "tt1341338", season = null, episode = null
        ).toList()
        val results = harness.repository.getStreamsFromAllAddons(
            type = "movie",
            videoId = "tt1341338",
            season = null,
            episode = null,
            priorityBingeGroup = "addon-release-group"
        ).toList()

        val groups = (results.last() as NetworkResult.Success).data
        assertEquals(listOf("Fast Addon"), groups.map { it.addonName })
        coVerify(exactly = 1) { harness.playbackAddonStreams.getStreams(any(), any(), any()) }
    }

    @Test
    fun `a full search does not reuse a plugin continuation`() = runTest {
        val scraper = compatibleScraper()
        val harness = newHarness(listOf(scraper))
        coEvery { harness.tmdbService.ensureTmdbId("tt1341338", "movie") } returns "123"
        every {
            harness.pluginManager.executeScrapersStreaming("123", "movie", null, null, "local-plugin-plugin", any())
        } returns flowOf(
            scraper to listOf(
                LocalScraperResult(
                    title = "Episode",
                    url = "https://stream.example/ep.m3u8"
                )
            )
        )

        harness.repository.getStreamsFromAllAddons(
            type = "movie",
            videoId = "tt1341338",
            season = null,
            episode = null,
            priorityBingeGroup = "local-plugin-plugin",
            preferredPluginOnly = true,
            continuePluginOnly = true
        ).toList()
        val results = harness.repository.getStreamsFromAllAddons(
            type = "movie",
            videoId = "tt1341338",
            season = null,
            episode = null,
            priorityBingeGroup = "local-plugin-plugin"
        ).toList()

        val groups = (results.last() as NetworkResult.Success).data
        assertEquals(setOf("Fast Addon", "Plugin"), groups.map { it.addonName }.toSet())
        coVerify(exactly = 1) { harness.playbackAddonStreams.getStreams(any(), any(), any()) }
    }

    @Test
    fun `repository grouping preserves each plugin provider name`() = runTest {
        assertPluginProviderNames(groupByRepository = true)
    }

    @Test
    fun `ungrouped plugins retain their existing group names`() = runTest {
        assertPluginProviderNames(groupByRepository = false)
    }

    private suspend fun assertPluginProviderNames(groupByRepository: Boolean) {
        val scrapers = listOf(
            compatibleScraper().copy(id = "first", name = "First provider"),
            compatibleScraper().copy(id = "second", name = "Second provider")
        )
        val harness = newHarness(scrapers)
        every { harness.pluginManager.groupStreamsByRepository } returns flowOf(groupByRepository)
        every { harness.pluginManager.repositories } returns flowOf(
            listOf(PluginRepository(id = "repo", name = "Repository", url = "https://repo.example"))
        )
        coEvery { harness.tmdbService.ensureTmdbId("tt1341338", "movie") } returns "123"
        every {
            harness.pluginManager.executeScrapersStreaming("123", "movie", null, null, null, false)
        } returns
            flowOf(*scrapers.map { scraper ->
                scraper to listOf(LocalScraperResult(
                    title = "Shared title",
                    url = "https://stream.example/${scraper.id}.m3u8"
                ))
            }.toTypedArray())

        val results = harness.repository.getStreamsFromAllAddons(
            type = "movie", videoId = "tt1341338", season = null, episode = null
        ).toList()
        val groups = (results.last() as NetworkResult.Success).data
        val pluginGroups = groups.filter { it.addonName != "Fast Addon" }
        assertEquals(
            if (groupByRepository) listOf("Repository") else scrapers.map { it.name },
            pluginGroups.map { it.addonName }
        )
        val streams = pluginGroups.flatMap { it.streams }
        assertEquals(scrapers.map { it.name }, streams.map { it.pluginSourceName })
        assertEquals(scrapers.map { pluginBingeGroup(scraperId = it.id, url = "https://stream.example/" + it.id + ".m3u8", title = "Shared title") }, streams.map { it.behaviorHints?.bingeGroup })
        assertEquals(listOf("Shared title", "Shared title"), streams.map { it.title })
        assertTrue(streams.all { stream ->
            stream.addonName == if (groupByRepository) "Repository" else stream.pluginSourceName
        })
        assertTrue(groups.single { it.addonName == "Fast Addon" }.streams.all { it.pluginSourceName == null })
    }

    private fun newHarness(enabledScrapers: List<ScraperInfo>,
        sources: MutableStateFlow<UsenetSourceConfiguration> = MutableStateFlow(UsenetSourceConfiguration()),
        usenetResults: Flow<BuiltInUsenetResult> = emptyFlow(),
        addons: List<Addon> = listOf(compatibleAddon()),
        serverSources: List<ServerStreamSource> = emptyList(),
        suppliedPlaybackAddonStreams: PlaybackAddonStreams? = null,
        activeProfile: MutableStateFlow<Int> = MutableStateFlow(1),
    ): Harness {
        val addon = compatibleAddon()
        val api = mockk<AddonApi>()
        val playbackAddonStreams = suppliedPlaybackAddonStreams ?: mockk<PlaybackAddonStreams>()
        if (suppliedPlaybackAddonStreams == null) {
            val policy = PlaybackHttpPolicy(PlaybackHttpMode.ASK)
            every { playbackAddonStreams.httpMode } returns mockk<PlaybackHttpModePreference> {
                every { state } returns MutableStateFlow(PlaybackHttpModeState(policy, reading = false))
                coEvery { awaitPolicy() } returns policy
            }
            coEvery { playbackAddonStreams.getStreams(any(), any(), any()) } returns Response.success(
            StreamResponseDto(
                streams = listOf(
                    StreamDto(
                        name = "Fast Stream",
                        url = "https://stream.example/video.m3u8"
                    )
                )
            )
            )
        }

        val addonRepository = mockk<AddonRepository>()
        every { addonRepository.getInstalledAddons() } returns flowOf(addons)
        coEvery { addonRepository.fetchAddon(addon.baseUrl) } returns NetworkResult.Success(addon)

        val pluginManager = mockk<PluginManager>(relaxed = true)
        every { pluginManager.enabledScrapers } returns flowOf(enabledScrapers)
        every { pluginManager.pluginsEnabled } returns flowOf(enabledScrapers.isNotEmpty())
        every { pluginManager.groupStreamsByRepository } returns flowOf(false)
        every { pluginManager.repositories } returns flowOf(emptyList())

        val profileManager = mockk<ProfileManager>(relaxed = true)
        every { profileManager.activeProfileId } returns activeProfile

        val tmdbService = mockk<TmdbService>(relaxed = true)
        val debridSettingsDataStore = mockk<DebridSettingsDataStore>()
        every { debridSettingsDataStore.settings } returns flowOf(DebridSettings())
        val presentation = mockk<DebridStreamPresentation>()
        every { presentation.apply(any(), any<DebridSettings>(), any(), any()) } answers {
            firstArg<List<AddonStreams>>()
        }
        val availability = mockk<LocalDebridAvailabilityService>()
        coEvery { availability.markChecking(any()) } coAnswers {
            firstArg<List<AddonStreams>>()
        }
        coEvery { availability.annotateCachedAvailability(any()) } coAnswers {
            firstArg<List<AddonStreams>>()
        }

        return Harness(
            repository = StreamRepositoryImpl(
                context = mockk<Context>(relaxed = true),
                api = api,
                playbackAddonStreams = playbackAddonStreams,
                addonRepository = addonRepository,
                pluginManager = pluginManager,
                profileManager = profileManager,
                debridSettingsDataStore = debridSettingsDataStore,
                tmdbService = tmdbService,
                debridStreamPresentation = presentation,
                localDebridAvailabilityService = availability,
                usenetSourceSettings = mockk<UsenetSourceSettings> {
                    every { read(any()) } answers { sources.value }
                },
                builtInUsenetService = mockk<BuiltInUsenetService> {
                    every { search(any(), any(), any(), any(), any()) } returns usenetResults
                },
                serverStreams = mockk {
                    every { isNativeRequest(any()) } returns false
                    every { revision } returns 0
                    every { sources(any(), any(), any(), any(), any()) } returns serverSources
                }
            ),
            playbackAddonStreams = playbackAddonStreams,
            tmdbService = tmdbService,
            addonRepository = addonRepository,
            pluginManager = pluginManager
        )
    }

    private fun compatibleAddon(): Addon = Addon(
        id = "fast-addon",
        name = "Fast Addon",
        version = "1.0.0",
        description = null,
        logo = ADDON_LOGO,
        baseUrl = "https://addon.example",
        catalogs = emptyList(),
        types = emptyList(),
        resources = listOf(
            AddonResource(
                name = "stream",
                types = listOf("movie"),
                idPrefixes = listOf("tt")
            )
        )
    )

    private fun compatibleScraper(): ScraperInfo = ScraperInfo(
        id = "plugin",
        name = "Plugin",
        description = "",
        version = "1.0.0",
        filename = "plugin.js",
        supportedTypes = listOf("movie"),
        enabled = true,
        manifestEnabled = true,
        logo = null,
        contentLanguage = emptyList(),
        repositoryId = "repo",
        formats = null,
        type = RepositoryType.NUVIO_JS
    )

    private companion object {
        const val ADDON_LOGO = "https://addon.example/logo.png"
    }

    private data class Harness(
        val repository: StreamRepositoryImpl,
        val playbackAddonStreams: PlaybackAddonStreams,
        val tmdbService: TmdbService,
        val addonRepository: AddonRepository,
        val pluginManager: PluginManager
    )
}
