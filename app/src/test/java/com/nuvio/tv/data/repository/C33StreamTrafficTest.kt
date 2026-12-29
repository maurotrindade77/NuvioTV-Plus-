package com.nuvio.tv.data.repository

import android.content.Context
import com.nuvio.tv.core.debrid.DebridStreamPresentation
import com.nuvio.tv.core.debrid.LocalDebridAvailabilityService
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.plugin.PluginManager
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.streams.*
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.core.usenet.BuiltInUsenetService
import com.nuvio.tv.core.usenet.BuiltInUsenetResult
import com.nuvio.tv.core.usenet.UsenetSourceConfiguration
import com.nuvio.tv.core.usenet.UsenetSourceSettings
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
import com.nuvio.tv.domain.model.RepositoryType
import com.nuvio.tv.domain.model.ScraperInfo
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.repository.AddonRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.Cache
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

import com.nuvio.tv.core.di.NetworkModule
import kotlinx.coroutines.awaitAll

class C33StreamTrafficTest {
    @Test fun repeatedLookups() = runBlocking {
        PlaybackHttpModeFixture().use { settings ->
            settings.save(PlaybackHttpMode.ALLOW)
            MockWebServer().use { server ->
                val cacheDir = Files.createTempDirectory("channel-addon").toFile()
                val ctx = mockk<Context>(relaxed = true)
                every { ctx.cacheDir } returns cacheDir
                val client = NetworkModule.provideAddonValidatedOkHttpClient(ctx,NetworkModule.provideOkHttpClient(ctx))
                val rt=NetworkModule.provideRetrofit(client,NetworkModule.provideMoshi())
                val lookup=PlaybackAddonStreams(rt,client,mockk<DeviceLocalPlayerPreferences> {
                    every { playbackHttpMode } returns settings.preferences })
                val addon=compatibleAddon().copy(baseUrl=server.url("/").toString(),resources=listOf(
                    AddonResource("stream",listOf("channel"),null)))
                val repo=newHarness(enabledScrapers=emptyList(),addons=listOf(addon),suppliedPlaybackAddonStreams=lookup,api=NetworkModule.provideAddonApi(rt)).repository
                server.dispatcher=object:okhttp3.mockwebserver.Dispatcher() {
                    override fun dispatch(request:okhttp3.mockwebserver.RecordedRequest):MockResponse {
                        val path=request.path.orEmpty()
                        val response=MockResponse().setHeader("Cache-Control","no-store")
                        return when {
                            path.contains("/meta/") -> response.setResponseCode(404)
                            path.endsWith("empty.json") -> response.setBody("""{"streams":[]}""")
                            path.endsWith("denied.json") -> response.setResponseCode(403)
                            path.endsWith("limit.json") -> response.setResponseCode(429).setHeader("Retry-After","60")
                            else -> response.setBody("""{"streams":[{"name":"Local","url":"https://fixture.invalid/a.m3u8"}]}""")
                        }
                    }
                }
                suspend fun fetch(id:String,force:Boolean=false) = repo.getStreamsFromAllAddons("channel",id,null,null,forceRefresh=force).toList().last()
                fun read()=List(server.requestCount) { server.takeRequest().path.orEmpty() }
                val firstBatch=List(8) { async { fetch("ok") } }.awaitAll()
                assertTrue(firstBatch.all { it is NetworkResult.Success })
                repeat(3) { fetch("ok") }
                val normal=server.requestCount
                repeat(3) { fetch("ok",true) }
                val manual=server.requestCount-normal
                repeat(2) { fetch("empty") }
                val empty=server.requestCount-manual-normal
                fetch("denied")
                val denied=server.requestCount-manual-normal-empty
                repeat(3) { fetch("limit") }
                val paths=read()
                println("AUDIT REPO normal=$normal refresh=$manual empty=$empty denied=$denied paths=$paths")
                assertEquals(1,normal)
                assertEquals(3,manual)
                assertEquals(2,empty)
                assertEquals(1,denied)
                assertEquals(1,paths.count { it.endsWith("limit.json") })
                // The preceding 429 protects the whole origin, including a different
                // channel and a new search scope. Never reset the shared cooldown.
                val key = com.nuvio.tv.data.local.liveOrigin(addon.baseUrl)
                val before = server.requestCount
                repo.getStreamsFromAllAddons("channel","selected",onlyOrigin=key).toList()
                assertEquals(before,server.requestCount)
                MockWebServer().use { available ->
                    available.dispatcher = server.dispatcher
                    val first = addon.copy(baseUrl=available.url("/").toString())
                    val second = addon.copy(id="second",baseUrl=available.url("/second/").toString())
                    val scoped = newHarness(enabledScrapers=emptyList(),addons=listOf(first,second),
                        suppliedPlaybackAddonStreams=lookup,api=NetworkModule.provideAddonApi(rt)).repository
                    val chosen = com.nuvio.tv.data.local.liveOrigin(first.baseUrl)
                    repeat(3) {
                        scoped.getStreamsFromAllAddons("channel","selected",onlyOrigin=chosen).toList()
                    }
                    assertEquals(1,available.requestCount)
                    assertTrue(available.takeRequest().path.orEmpty().endsWith("/stream/channel/selected.json"))
                    assertTrue(scoped.getCachedStreamsFromAllAddons("channel","selected").isNullOrEmpty())
                    assertTrue(!scoped.getCachedStreamsFromAllAddons("channel","selected",onlyOrigin=chosen).isNullOrEmpty())
                }
                client.cache?.close()
                cacheDir.deleteRecursively()
                Unit
            }
        }
    }
    private fun newHarness(api: AddonApi, enabledScrapers: List<ScraperInfo>,
        sources: MutableStateFlow<UsenetSourceConfiguration> = MutableStateFlow(UsenetSourceConfiguration()),
        usenetResults: Flow<BuiltInUsenetResult> = emptyFlow(),
        addons: List<Addon> = listOf(compatibleAddon()),
        serverSources: List<ServerStreamSource> = emptyList(),
        suppliedPlaybackAddonStreams: PlaybackAddonStreams? = null,
        activeProfile: MutableStateFlow<Int> = MutableStateFlow(1),
    ): Harness {
        val addon = compatibleAddon()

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
