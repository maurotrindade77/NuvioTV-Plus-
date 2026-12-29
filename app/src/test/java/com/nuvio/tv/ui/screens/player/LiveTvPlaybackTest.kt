package com.nuvio.tv.ui.screens.player

import androidx.datastore.preferences.core.mutablePreferencesOf
import com.nuvio.tv.data.local.*
import com.nuvio.tv.data.mapper.toDomainOrNull
import com.nuvio.tv.data.remote.dto.MetaPreviewDto
import com.nuvio.tv.domain.model.*
import com.nuvio.tv.ui.screens.livetv.tvCatalogs
import com.nuvio.tv.ui.screens.settings.tracePages
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.mediaserver.ServerCatalog
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.CatalogRepository
import com.nuvio.tv.ui.screens.livetv.LiveTvViewModel
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

class LiveTvPlaybackTest {
    private val origin = liveOrigin("https://fixture.invalid/a")
    private val other = liveOrigin("https://fixture.invalid/b")
    private val channel = LiveChannel(origin, "channel", "sport", "Sport", "Alpha")

    @Test fun catalogUsesExactGenreAndKeepsTheOriginalKind() {
        val sports = CatalogDescriptor(ContentType.TV, id = "sports", name = "Canais de Esportes",
            extra = listOf(CatalogExtra("genre", true, listOf("Esportes", "Notícias")), CatalogExtra("skip")),
            pageSize = 4)
        val addon = Addon("tv", "Fixture", version = "1", description = null, logo = null, baseUrl = "test",
            catalogs = listOf(sports, sports.copy(id = "all", extra = emptyList()),
                sports.copy(id = "search", extraRequired = listOf("search")), sports.copy(type = ContentType.MOVIE, rawType = "movie")),
            types = listOf(ContentType.TV), resources = emptyList())
        val catalogs = tvCatalogs(mapOf(origin to addon))
        assertEquals(listOf("sports", "all"), catalogs.map { it.descriptor.id })
        assertEquals("Esportes", catalogs.first().initial)
        assertNull(catalogs.last().initial)
        assertEquals(4, catalogs.first().descriptor.skipStep())
        assertTrue(isSeriesLikeType("tv"))
        assertFalse(LivePlaybackUiPolicy.isLiveContentType("tv"))
        assertTrue(LivePlaybackUiPolicy.isLiveContentType("channel"))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun switchingCatalogCancelsTheOldPageAndPreservesTheSelectedProfile() = runTest {
        val profile = MutableStateFlow(1)
        val profiles = mockk<ProfileManager> { every { activeProfileId } returns profile }
        val sessions = LiveSessions()
        val factory = mockk<ProfileDataStoreFactory> {
            every { liveSessions } returns sessions
            every { get(any(), LiveTvLists.FEATURE).data } returns flowOf(mutablePreferencesOf())
        }
        val sports = CatalogDescriptor(ContentType.TV, id = "sports", name = "Sports",
            extra = listOf(CatalogExtra("genre", true, listOf("Esportes")), CatalogExtra("skip")))
        val provider = Addon("a", "Alpha", version = "1", description = null, logo = null, baseUrl = "test",
            catalogs = listOf(sports, sports.copy(id = "all", extra = listOf(CatalogExtra("skip")))),
            types = listOf(ContentType.TV), resources = emptyList())
        val installed = MutableStateFlow(listOf(provider))
        val addons = mockk<AddonRepository> { every { getInstalledAddons() } returns installed }
        val servers = mockk<ServerCatalog> { every { searchAddons } returns flowOf(emptyList()) }
        val requests = mutableListOf<Triple<String, Int, Map<String, String>>>()
        var cancelled = false
        val repository = mockk<CatalogRepository>()
        every { repository.getCatalog(any(),any(),any(),any(),any(),any(),any(),any(),any(),any(),any()) } answers {
            val id = arg<String>(3)
            val skip = arg<Int>(6)
            requests.add(Triple(id, skip, arg(8)))
            flow {
                if (id == "sports") try { delay(500) } finally { cancelled = !currentCoroutineContext().isActive }
                val item = checkNotNull(MetaPreviewDto("$id-$skip", if (skip == 0) "channel" else "tv",
                    "Sport").toDomainOrNull("tv"))
                emit(NetworkResult.Success(CatalogRow("a", "Alpha", "test", id, id, ContentType.TV,
                    items = listOf(item), supportsSkip = true, nextSkip = skip + 4)))
            }
        }
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val vm = LiveTvViewModel(profiles, factory, addons, servers, repository)
        try {
            runCurrent()
            assertEquals(Triple("sports", 0, mapOf("genre" to "Esportes")), requests.single())
            vm.select(vm.guide.catalogs.last(), null)
            advanceUntilIdle()
            assertTrue(cancelled)
            vm.load()
            advanceUntilIdle()
            assertEquals(Triple("all", 4, emptyMap<String, String>()), requests.last())
            assertEquals(listOf("channel", "tv"), vm.guide.row!!.items.map { it.apiType })
            installed.value = listOf(provider.copy(enabled = false))
            advanceUntilIdle()
            assertNull(vm.guide.row)
            profile.value = 2
            // collectLatest joins the preceding reader on Default, outside the virtual clock.
            while (vm.guide.profile != 2) withContext(Dispatchers.Default) { yield() }
            advanceUntilIdle()
            assertEquals(2, vm.guide.profile)
            assertTrue(vm.guide.catalogs.isEmpty())
            assertEquals(3, requests.size)
        } finally {
            try {
                vm.viewModelScope.coroutineContext.job.cancelAndJoin()
            } finally {
                Dispatchers.resetMain()
            }
        }
    }

    @Test fun c47SearchIsExplicitSingleFlightCancellableAndBoundToOneProfile() = runTest {
        val profile = MutableStateFlow(1)
        val profiles = mockk<ProfileManager> { every { activeProfileId } returns profile }
        val sessions = LiveSessions()
        val factory = mockk<ProfileDataStoreFactory> {
            every { liveSessions } returns sessions
            every { get(any(), LiveTvLists.FEATURE).data } returns flowOf(mutablePreferencesOf())
        }
        val sports = CatalogDescriptor(ContentType.TV, id = "sports", name = "Sports",
            extraRequired = listOf("search"), extraSupported = listOf("skip"),
            extra = listOf(CatalogExtra("genre", true, listOf("Esportes"))))
        val provider = Addon("a","Alpha",version="1",description=null,logo=null,baseUrl="test",
            catalogs=listOf(sports), types=listOf(ContentType.TV), resources=emptyList())
        val installed = MutableStateFlow(listOf(provider))
        val addons = mockk<AddonRepository> { every { getInstalledAddons() } returns installed }
        val servers = mockk<ServerCatalog> { every { searchAddons } returns flowOf(emptyList()) }
        val requests = mutableListOf<Triple<String, Int, Map<String, String>>>()
        var cancelled = false
        val repository = mockk<CatalogRepository>()
        every { repository.getCatalog(any(),any(),any(),any(),any(),any(),any(),any(),any(),any(),any()) } answers {
            val id = arg<String>(3)
            val skip = arg<Int>(6)
            requests.add(Triple(id, skip, arg(8)))
            flow {
                if (id == "sports") try { delay(500) } finally { cancelled = !currentCoroutineContext().isActive }
                val item = checkNotNull(MetaPreviewDto("$id-$skip", if (skip == 0) "channel" else "tv",
                    "Sport").toDomainOrNull("tv"))
                emit(NetworkResult.Success(CatalogRow("a", "Alpha", "test", id, id, ContentType.TV,
                    items = listOf(item), supportsSkip = true, nextSkip = skip + 4)))
            }
        }
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val vm = LiveTvViewModel(profiles, factory, addons, servers, repository)
        try {
            runCurrent()
            val key = vm.guide.searchable.single().key
            listOf("h","hb","hbo","HBO + & Ação").forEach { vm.editSearch(it,key,"Esportes") }
            runCurrent()
            assertTrue(requests.isEmpty())
            repeat(3) { vm.searchPage(false) }
            runCurrent()
            assertEquals(Triple("sports",0,mapOf("genre" to "Esportes","search" to "HBO + & Ação")),requests.single())
            vm.editSearch("ESPN",key,"Esportes")
            advanceUntilIdle()
            assertTrue(cancelled)
            assertNull(vm.guide.search.results)
            vm.searchPage(false)
            advanceUntilIdle()
            // The index runs on Dispatchers.Default, outside the virtual test scheduler.
            // Wait for the completed state, never for a fixed amount of wall time.
            while (vm.guide.search.loading) withContext(Dispatchers.Default) { yield() }
            assertEquals("ESPN",requests.last().third["search"])
            assertEquals(1,vm.guide.search.results!!.items.size)
            assertEquals("sports-0", vm.guide.visited.single().channel.id)
            assertEquals(2,requests.size)
            repeat(2) { vm.searchPage(true) }
            runCurrent()
            assertEquals(4,requests.last().second)
            vm.cancelSearch()
            advanceUntilIdle()
            assertEquals(1,vm.guide.search.results!!.items.size)
            assertEquals(3,requests.size)
            profile.value = 2
            while (vm.guide.profile != 2) withContext(Dispatchers.Default) { yield() }
            advanceUntilIdle()
            assertEquals("",vm.guide.search.query)
            assertTrue(vm.guide.visited.isEmpty())
            assertNull(vm.guide.search.results)
            assertEquals(3,requests.size)
        } finally {
            try {
                vm.viewModelScope.coroutineContext.job.cancelAndJoin()
            } finally {
                Dispatchers.resetMain()
            }
        }
    }

    @Test fun sameTitleAtDifferentOriginsPersistsWithoutTheProviderAddress() {
        val first = mutablePreferencesOf()
        val second = mutablePreferencesOf()
        val sibling = channel.copy(origin = other, addon = "Beta")
        LiveTvLists.update(first) { it.toggle(channel).toggle(sibling) }
        assertEquals(2, LiveTvLists.read(first).favorites.size)
        assertTrue(LiveTvLists.read(second).favorites.isEmpty())
        LiveTvLists.update(first) { it.toggle(channel.copy(title = "Same channel in another catalog")) }
        assertEquals(listOf(sibling), LiveTvLists.read(first).favorites)
        assertFalse(first.toString().contains("fixture.invalid"))
        assertFalse(channel.copy(id = "https://fixture.invalid/movie?token=secret").safeToSave())
    }

    @Test fun staticWarningAndBufferingAreIgnoredAndTunneledPlaybackCanConfirmWithoutFrame() {
        val visit = LiveVisit(channel.copy(type = "tv"))
        assertNull(visit.confirm(origin, "Alpha", false, true, 1))
        assertNull(visit.confirm(origin, "Alpha", true, false, 2))
        assertNull(visit.confirm(null, "Alpha", true, true, 3))
        val confirmed = checkNotNull(visit.confirm(origin, "Alpha", true, true, 4))
        assertEquals("tv", confirmed.type)
        assertNull(visit.confirm(origin, "Alpha", true, true, 5))
        assertEquals(other, visit.confirm(other, "Beta", true, true, 6)?.origin)
    }

    @Test fun tenPerOriginAndTenCombinedSurviveRevisitsAndLateWrites() {
        var lists = LiveTvLists()
        for (number in 1L..13L) {
            lists = lists.watched(channel.copy(id = "$number", accessed = number))
                .watched(channel.copy(origin = other, id = "$number", accessed = number + 20))
        }
        assertEquals(20, lists.recent.size)
        assertEquals(10, lists.visible(false, null).size)
        assertEquals(10, lists.visible(false, origin).size)
        val revisit = channel.copy(id = "4", accessed = 40L)
        lists = lists.watched(revisit).watched(revisit.copy(accessed = 4L))
        assertEquals(revisit, lists.visible(false, null).first())
        assertEquals(20, lists.recent.size)
    }

    @Test fun denseTracePreservesEveryCharacterAcrossPageAndEventBoundaries() {
        val body = (0..70).joinToString("\n") { "t+${it}ms #1 " + "event ".repeat(it) + "final=$it" }
        for (capacity in listOf(37, 100, 500)) {
            val pages = tracePages(body) { it.length.coerceAtMost(capacity) }
            assertEquals(body, pages.joinToString("") { body.substring(it.start, it.end) })
            assertTrue(pages.all { body.substring(it.start, it.end).removeSuffix("\n").length <= capacity })
        }
    }
}
