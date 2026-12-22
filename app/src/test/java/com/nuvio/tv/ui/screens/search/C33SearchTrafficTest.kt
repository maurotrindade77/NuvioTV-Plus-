package com.nuvio.tv.ui.screens.search

import android.content.Context
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.local.SearchHistoryDataStore
import com.nuvio.tv.data.local.WatchedSeriesStateHolder
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.CatalogExtra
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.CatalogRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import com.nuvio.tv.ui.components.posteroptions.PosterOptionsController
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger


import com.nuvio.tv.core.di.NetworkModule
import com.nuvio.tv.data.repository.CatalogRepositoryImpl
import com.nuvio.tv.data.remote.api.*
import com.nuvio.tv.data.local.PlaybackHttpModeFixture
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.repository.StreamSearchSessionCache
import com.nuvio.tv.data.repository.StreamSearchRequestKey
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.Stream
import okhttp3.mockwebserver.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import androidx.lifecycle.viewModelScope

@OptIn(ExperimentalCoroutinesApi::class)
class C33SearchTrafficTest {
    private val currentProfile = MutableStateFlow(1)
    private val mainDispatcher = StandardTestDispatcher()
    @Before fun setUp() { Dispatchers.setMain(mainDispatcher) }
    @After fun tearDown() { Dispatchers.resetMain() }
    private val scratchDir = Files.createTempDirectory("synthetic-addon").toFile()
    private val ctx: Context = mockk<Context>(relaxed = true) { every { cacheDir } returns this@C33SearchTrafficTest.scratchDir }
    private val client by lazy { NetworkModule.provideAddonValidatedOkHttpClient(ctx,
        NetworkModule.provideOkHttpClient(ctx)).newBuilder().proxy(java.net.Proxy.NO_PROXY).build() }
    private val rt by lazy { NetworkModule.provideRetrofit(client, NetworkModule.provideMoshi()) }
    private val layout = mockk<LayoutPreferenceDataStore> {
        every { customPosterUrlPattern } returns flowOf("")
        every { customPosterEnabledScreens } returns flowOf(com.nuvio.tv.core.poster.CustomPosterScreen.ALL)
    }
    @After fun clean() { client.cache?.close(); scratchDir.deleteRecursively() }

    @Test fun duplicateSearchNoStore() = checkSearch(200, "no-store", 1)
    @Test fun duplicateSearchThrottled() = checkSearch(429, "no-store", 1)
    @Test fun duplicateSearchUnavailable() = checkSearch(503, "no-store", 1)
    @Test fun searchCacheable() = checkSearch(200, "public, max-age=60", 1)
    private fun checkSearch(status: Int, cache: String, expected: Int) = runTest {
        MockWebServer().use { server ->
            repeat(4) {
                val r = MockResponse().setResponseCode(status).setHeader("Cache-Control", cache)
                    .setBody("""{"metas":[]}""")
                if(status==429 || status==503) r.setHeader("Retry-After","60")
                server.enqueue(r)
            }
            val addon = searchableAddon().copy(baseUrl=server.url("/").toString())
            val repo = CatalogRepositoryImpl(ctx, NetworkModule.provideAddonApi(rt),layout,mockk(relaxed=true))
            val vm = newViewModel(GatedAddonRepository(addon, CompletableDeferred(Unit)), repo)
            runCurrent()
            vm.onEvent(SearchEvent.QueryChanged("bola"))
            advanceTimeBy(149); runCurrent(); assertEquals(0,server.requestCount)
            advanceTimeBy(1); runCurrent()
            val first = checkNotNull(server.takeRequest(4,TimeUnit.SECONDS))
            repeat(20) { Thread.sleep(10); runCurrent() }
            assertEquals(1,server.requestCount)
            advanceTimeBy(200); runCurrent()
            repeat(25) { Thread.sleep(10); runCurrent() }
            println("AUDIT SEARCH status=$status cache=$cache network="+server.requestCount+" UA="+first.getHeader("User-Agent")+" path="+first.path)
            assertEquals(expected,server.requestCount)
            assertEquals("/catalog/movie/top/search=bola.json", first.path)
            if (status == 200 && cache == "no-store") {
                currentProfile.value = 2
                runCurrent()
                assertEquals("", vm.uiState.value.query)
                vm.onEvent(SearchEvent.QueryChanged("bola"))
                advanceTimeBy(400)
                runCurrent()
                assertEquals(first.path, server.takeRequest(4, TimeUnit.SECONDS)?.path)
                assertEquals(2, server.requestCount)
            }
            assertEquals("Nuvio/"+com.nuvio.tv.BuildConfig.VERSION_NAME,first.getHeader("User-Agent"))
            vm.viewModelScope.cancel()
        }
    }

    @Test fun streamCooldown() = runBlocking {
        PlaybackHttpModeFixture().use { fixture ->
            fixture.save(PlaybackHttpMode.ALLOW)
            for(status in listOf(429,503)) for(wait in listOf(true,false)) {
                MockWebServer().use { server ->
                    repeat(4) {
                        val reply=MockResponse().setResponseCode(status)
                        if(wait) reply.setHeader("Retry-After","60")
                        server.enqueue(reply)
                    }
                    val api = createPlaybackAddonApi(rt,client)
                    repeat(3) {
                        val result=api.getStreamsForPlayback(server.url("/stream/tv/abc.json").toString(),
                            fixture.preferences,forceRefresh=it>0)
                        assertEquals(status,result.code())
                        result.errorBody()?.close()
                    }
                    val first=server.takeRequest()
                    println("AUDIT STREAM status=$status wait=$wait calls=3 network="+server.requestCount+" UA="+first.getHeader("User-Agent"))
                    assertEquals("Nuvio/"+com.nuvio.tv.BuildConfig.VERSION_NAME, first.getHeader("User-Agent"))
                    assertEquals(if(wait || status == 429) 1 else 3,server.requestCount)
                }
            }
        }
    }

    @Test fun cacheAndRefresh() = runBlocking {
        PlaybackHttpModeFixture().use { fixture ->
            fixture.save(PlaybackHttpMode.ALLOW)
            MockWebServer().use { server ->
                repeat(10) { server.enqueue(MockResponse().setHeader("Cache-Control","no-store")
                    .setBody("""{"streams":[{"url":"https://fixture.invalid/item"}]}""")) }
                val api=createPlaybackAddonApi(rt,client)
                val cache=StreamSearchSessionCache(fixture.preferences.state)
                val policy=fixture.preferences.awaitPolicy()
                val key=StreamSearchRequestKey(1,"tv","abc",null,null,"fixture",httpPolicy=policy)
                suspend fun request(force:Boolean) = cache.observe(key,force) { flow {
                    val data=api.getStreamsForPlayback(server.url("/stream/tv/abc.json").toString(),fixture.preferences,policy,force)
                    val url=checkNotNull(data.body()?.streams?.single()?.url)
                    emit(NetworkResult.Success(listOf(AddonStreams("test",null,listOf(Stream(null,null,null,url,null,null,null,null,null,"test",null))))))
                } }.toList()
                coroutineScope { repeat(8) { launch { request(false) } } }
                repeat(3) { request(false) }
                println("AUDIT REUSE requests=11 network="+server.requestCount)
                assertEquals(1,server.requestCount)
                repeat(3) { request(true) }
                println("AUDIT REFRESH forced=3 cumulative="+server.requestCount)
                assertEquals(4,server.requestCount)
            }
        }
    }
    @Test fun oneRequestPerCatalogAndTerm() = compareCatalogs(500L,3,3)
    @Test fun typingQuickly() = compareCatalogs(80L,1,1)
    private fun compareCatalogs(keyMs: Long, expectedFirst: Int, expectedOther: Int) = runTest {
        MockWebServer().use { server ->
            repeat(12) { server.enqueue(MockResponse().setHeader("Cache-Control","no-store").setBody("""{"metas":[]}""")) }
            val first = searchableAddon().copy(baseUrl=server.url("/first").toString())
            val other = first.copy(id="other",name="Other",baseUrl=server.url("/other").toString())
            val installed = mockk<AddonRepository> { every { getInstalledAddons() } returns flowOf(listOf(first,other)) }
            val repo = CatalogRepositoryImpl(ctx,NetworkModule.provideAddonApi(rt),layout,mockk(relaxed=true))
            val vm = newViewModel(installed,repo)
            runCurrent()
            for (q in listOf("b","bo","bol","bola")) {
                vm.onEvent(SearchEvent.QueryChanged(q))
                advanceTimeBy(keyMs); runCurrent()
                repeat(10) { Thread.sleep(10); runCurrent() }
            }
            advanceTimeBy(500); runCurrent()
            // Real HTTP pacing is independent of the virtual debounce clock.
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (server.requestCount < expectedFirst + expectedOther && System.nanoTime() < deadline) {
                Thread.sleep(10)
                runCurrent()
            }
            val paths = List(server.requestCount) { server.takeRequest().path.orEmpty() }
            println("AUDIT PREFIX keyMs=$keyMs paths=$paths")
            assertEquals(expectedFirst,paths.count { it.startsWith("/first/") })
            assertEquals(expectedOther,paths.count { it.startsWith("/other/") })
            vm.viewModelScope.cancel()
        }
    }
    @Test fun lookupAndOtherResources() = runBlocking {
        PlaybackHttpModeFixture().use { settings ->
            settings.save(PlaybackHttpMode.ALLOW)
            MockWebServer().use { server ->
                repeat(8) { server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After","60")) }
                val api=createPlaybackAddonApi(rt,client)
                val addon=NetworkModule.provideAddonApi(rt)
                fun url(resource:String) = server.url("/$resource.json").toString()
                repeat(2) {
                    api.getStreamsForPlayback(url("stream/tv/one"),settings.preferences).errorBody()?.close()
                }
                assertEquals(1,server.requestCount)
                addon.getCatalog(url("catalog/tv/test")).errorBody()?.close()
                addon.getMeta(url("meta/tv/test")).errorBody()?.close()
                addon.getSubtitles(url("subtitles/tv/test")).errorBody()?.close()
                addon.getManifest(url("manifest")).errorBody()?.close()
                val paths = List(server.requestCount) { server.takeRequest().path.orEmpty() }
                println("AUDIT CROSS_RESOURCE calls=6 paths=$paths")
                assertEquals(1,paths.size)
            }
        }
    }
    @Test fun separateLiveStreamOrigin() = runBlocking {
        PlaybackHttpModeFixture().use { settings ->
            settings.save(PlaybackHttpMode.ALLOW)
            MockWebServer().use { server ->
                repeat(6) { server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After","60")) }
                val api=createPlaybackAddonApi(rt,client)
                val source=server.url("/stream/tv/fixture.json").toString()
                val manifest=server.url("/index.m3u8").toString()
                val hls=com.nuvio.tv.ui.screens.player.PlayerPlaybackNetworking.createHttpClient(
                    sourceUrl=manifest,httpAccess=com.nuvio.tv.core.network.MediaHttpAccess(resource="HLS"))
                repeat(3) {
                    val r=api.getStreamsForPlayback(source,settings.preferences)
                    r.errorBody()?.close()
                    assertEquals(429,r.code())
                    hls.newCall(okhttp3.Request.Builder().url(manifest).build()).execute().use { assertEquals(429,it.code) }
                }
                val paths = List(server.requestCount) { server.takeRequest().path.orEmpty() }
                println("AUDIT SEPARATE calls=6 paths=$paths")
                assertEquals(listOf("/stream/tv/fixture.json","/index.m3u8"),paths)
            }
        }
    }
    @Test fun channelMetaFallback() = runBlocking {
        for (status in listOf(200,404,429,503)) {
            MockWebServer().use { server ->
                repeat(4) {
                    val reply=MockResponse().setResponseCode(status).setHeader("Cache-Control","no-store")
                        .setBody("""{"meta":{"id":"live001","type":"channel","name":"Local"}}""")
                    if(status==429 || status==503) reply.setHeader("Retry-After","60")
                    server.enqueue(reply)
                }
                val base = server.url("/").toString().trimEnd('/')
                val addon = searchableAddon().copy(baseUrl=base,types=listOf(ContentType.CHANNEL),
                    rawTypes=listOf("channel"), resources=listOf(com.nuvio.tv.domain.model.AddonResource("meta",listOf("channel"),null)))
                val installed = mockk<AddonRepository> { every { getInstalledAddons() } returns flowOf(listOf(addon)) }
                val repo=com.nuvio.tv.data.repository.MetaRepositoryImpl(context=ctx, api=NetworkModule.provideAddonApi(rt),addonRepository=installed,serverCatalog=mockk(relaxed=true))
                val result=repo.getMetaForDetails("channel","live001",base).toList().last()
                assertEquals(status == 200, result is NetworkResult.Success)
                val paths=List(server.requestCount) { server.takeRequest().path.orEmpty() }
                println("AUDIT META status=$status paths=$paths")
                assertEquals(1, paths.size)
                assertEquals(1,paths.distinct().size)
            }
        }
    }
    @Test fun onlyCompatibleInstallationAndPrefixReceiveMeta() = runBlocking {
        MockWebServer().use { server ->
            val root = server.url("/").toString()
            fun meta(type: String, prefix: String) =
                com.nuvio.tv.domain.model.AddonResource("meta", listOf(type), listOf(prefix))
            val unsupported = searchableAddon().copy(baseUrl = root + "bad", rawTypes = listOf("movie"),
                resources = listOf(meta("movie", "other:"), meta("series", "tt")))
            val preferred = unsupported.copy(baseUrl = root + "first", resources = listOf(meta("movie", "tt")))
            val valid = preferred.copy(baseUrl = root + "second")
            val installed = mockk<AddonRepository> {
                every { getInstalledAddons() } returns flowOf(listOf(unsupported, valid, preferred,
                    preferred.copy(baseUrl = preferred.baseUrl + "/")))
            }
            repeat(8) { server.enqueue(MockResponse().setResponseCode(404)) }
            val repo = com.nuvio.tv.data.repository.MetaRepositoryImpl(ctx, NetworkModule.provideAddonApi(rt),
                installed, mockk(relaxed = true))
            assertTrue(repo.getMeta(unsupported.baseUrl, "movie", "tt1").toList().last() is NetworkResult.Error)
            assertEquals(0, server.requestCount)
            val response = repo.getMetaForDetails("movie", "tt1", preferred.baseUrl).toList().last()
            assertEquals(NetworkResult.META_NOT_FOUND_CODE, (response as NetworkResult.Error).code)
            assertEquals(2, server.requestCount)
            assertEquals("/first/meta/movie/tt1.json", server.takeRequest().path)
            assertEquals("/second/meta/movie/tt1.json", server.takeRequest().path)
        }
    }

    @Test fun simultaneousFailuresDoNotStartANewPass() = runBlocking {
        MockWebServer().use { server ->
            repeat(10) { server.enqueue(MockResponse().setResponseCode(404).setHeadersDelay(250, TimeUnit.MILLISECONDS)) }
            val first = searchableAddon().copy(baseUrl = server.url("/first").toString(),
                resources = listOf(com.nuvio.tv.domain.model.AddonResource("meta", emptyList(), null)))
            val installed = mockk<AddonRepository> { every { getInstalledAddons() } returns flowOf(listOf(first)) }
            val repo = com.nuvio.tv.data.repository.MetaRepositoryImpl(ctx, NetworkModule.provideAddonApi(rt),
                installed, mockk(relaxed = true))
            val calls = List(8) { async { repo.getMetaForDetails("movie", "tt1", first.baseUrl).toList().last() } }
            assertTrue(calls.awaitAll().all { it is NetworkResult.Error })
            assertEquals(1, server.requestCount)
            repo.getMetaForDetails("movie", "tt1", first.baseUrl).toList()
            assertEquals(2, server.requestCount)
        }
    }

    private fun newViewModel(
        addonRepository: AddonRepository,
        catalogRepository: CatalogRepository,
        history: SearchHistoryDataStore = mockk(relaxed = true)
    ): SearchViewModel {
        val layoutPreferences = mockk<LayoutPreferenceDataStore>()
        every { layoutPreferences.discoverLocation } returns flowOf(com.nuvio.tv.domain.model.DiscoverLocation.OFF)
        every { layoutPreferences.posterCardWidthDp } returns flowOf(126)
        every { layoutPreferences.posterLabelsEnabled } returns flowOf(true)
        every { layoutPreferences.catalogAddonNameEnabled } returns flowOf(true)
        every { layoutPreferences.posterCardHeightDp } returns flowOf(189)
        every { layoutPreferences.posterCardCornerRadiusDp } returns flowOf(12)
        every { layoutPreferences.catalogTypeSuffixEnabled } returns flowOf(true)
        every { layoutPreferences.hideUnreleasedContent } returns flowOf(false)

        every { history.recentSearches } returns flowOf(emptyList())

        val watchProgress = mockk<WatchProgressRepository>()
        every { watchProgress.observeWatchedMovieIds() } returns flowOf(emptySet())

        val watchedSeries = mockk<WatchedSeriesStateHolder>()
        every { watchedSeries.fullyWatchedSeriesIds } returns MutableStateFlow(emptySet())

        return SearchViewModel(
            profileManager = mockk { every { activeProfileId } returns currentProfile },
            addonRepository = addonRepository,
            catalogRepository = catalogRepository,
            metaRepository = mockk(relaxed = true),
            discoverSelectionDataStore = mockk(relaxed = true),
            layoutPreferenceDataStore = layoutPreferences,
            searchHistoryDataStore = history,
            watchProgressRepository = watchProgress,
            watchedSeriesStateHolder = watchedSeries,
            posterOptions = mockk<PosterOptionsController>(relaxed = true),
            serverCatalog = mockk { every { searchAddons } returns flowOf(emptyList()) },
            context = mockk<Context>(relaxed = true)
        )
    }

    private class GatedAddonRepository(
        private val addon: Addon,
        private val firstLookupGate: CompletableDeferred<Unit>
    ) : AddonRepository {
        private val lookups = AtomicInteger()

        override fun getInstalledAddons(): Flow<List<Addon>> = flow {
            if (lookups.getAndIncrement() == 0) {
                firstLookupGate.await()
            }
            emit(listOf(addon))
        }

        override suspend fun fetchAddon(baseUrl: String): NetworkResult<Addon> = error("unused")
        override suspend fun addAddon(url: String) = error("unused")
        override suspend fun removeAddon(url: String) = error("unused")
        override suspend fun setAddonOrder(urls: List<String>) = error("unused")
        override suspend fun setAddonEnabled(url: String, enabled: Boolean) = error("unused")
    }

    private fun searchableAddon(): Addon {
        val catalog = CatalogDescriptor(
            type = ContentType.MOVIE,
            id = "top",
            name = "Top",
            extra = listOf(CatalogExtra(name = "search"))
        )
        return Addon(
            id = "addon",
            name = "Addon",
            version = "1",
            description = null,
            logo = null,
            baseUrl = "https://example.test",
            catalogs = listOf(catalog),
            types = listOf(ContentType.MOVIE),
            resources = emptyList()
        )
    }
}
