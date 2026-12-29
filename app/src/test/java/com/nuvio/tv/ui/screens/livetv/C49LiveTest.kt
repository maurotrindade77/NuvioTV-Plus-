package com.nuvio.tv.ui.screens.livetv

import android.content.Context
import androidx.datastore.preferences.core.mutablePreferencesOf
import com.nuvio.tv.data.local.*
import com.nuvio.tv.data.remote.api.AddonApi
import com.nuvio.tv.data.remote.dto.MetaDto
import com.nuvio.tv.data.remote.dto.MetaResponseDto
import com.nuvio.tv.data.repository.MetaRepositoryImpl
import com.nuvio.tv.domain.model.*
import com.nuvio.tv.ui.screens.library.*
import io.mockk.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Response

class C49LiveTest {
    private val session = LiveSession().scope(1)
    private val search = CatalogDescriptor(ContentType.TV, id="tv", name="TV", extraRequired=listOf("search"))
    private val best = Addon("a","BestCine",version="1",description=null,logo=null,
        baseUrl="https://a.invalid", types=listOf(ContentType.TV),catalogs=listOf(search),
        resources=listOf("stream","meta").map { AddonResource(it,listOf("tv"),null) })
    private val fenix = best.copy(id="b",name="Fênix",baseUrl="https://b.invalid")
    private val a = LiveChannel(liveOrigin(best.baseUrl),"tv","1","GE TV",best.name)
    private val b = a.copy(origin=liveOrigin(fenix.baseUrl),addon=fenix.name)
    private val origins = mapOf(a.origin to best,b.origin to fenix)
    private val shelf = ChannelShelf(session,origins=origins,writable=true)
    private val target = TvCatalog(b.origin,fenix,search)
    private val pending = ChannelSearch("ge tv",target,loading=true)
    private val guide = TvGuide(1,origins=origins,scope=session,searchable=listOf(target),search=pending,
        lists=LiveTvLists(favorites=listOf(a,a.copy(id="2",title="Ge TV"))))
    private val page = CatalogRow("b","Fênix",fenix.baseUrl,"tv","TV",ContentType.TV,items=listOf(
        MetaPreview("1", ContentType.TV, name="GE TV HD",poster=null,posterShape=PosterShape.POSTER,
            background=null,logo=null,description=null,releaseInfo=null,imdbRating=null,genres=emptyList())))
    private val hits = target.channelHits(page)
    private fun saved(name:String, type:String="tv") = LibraryEntry(name,type,name,null,background=null,logo=null,
        description=null,releaseInfo=null,imdbRating=null,genres=emptyList(),addonBaseUrl=best.baseUrl)
    private val event = SportsEvent(1,10,"NBB: Cruzeiro x Botafogo",listOf("GE TV"),false,false,false)

    @Test fun submittedSearchFeedsSportsAndRetainsBothProviderVariants() {
        assertEquals(2,event.links(guide.sportsChannels()).size)
        val updated = guide.completeSearch(pending,page,hits)
        assertEquals(listOf(1,2), event.links(updated.sportsChannels()).groupBy { it.origin }.values.map { it.size }.sorted())
        val repeat = updated.copy(search=pending).completeSearch(pending,page,hits)
        assertEquals(3,event.links(repeat.sportsChannels()).size)
        assertEquals(2,event.links(repeat.copy(origins=mapOf(a.origin to best)).sportsChannels()).size)
    }

    @Test fun cancelledReplacedOrDisabledSearchCannotPopulateIndex() {
        for (state in listOf(guide.copy(search=pending.copy()),guide.copy(searchable=emptyList()),
                guide.copy(origins=emptyMap()),guide.copy(origins=mapOf(b.origin to fenix.copy(enabled=false))))) {
            assertSame(state,state.completeSearch(pending,page,hits))
        }
        assertTrue(guide.completeSearch(pending,null,hits).visited.isEmpty())
        assertTrue(guide.completeSearch(pending,page,listOf(ChannelHit(a))).visited.isEmpty())
    }

    @Test fun shortStationNamesHaveWordBoundariesAndNumbersAreDistinct() {
        val titles = listOf("GE TV","Ge TV","GETV HD","MTV Biggest Pop","Garage TV Ao Vivo","Pluto TV Viagens")
        assertEquals(titles.take(3),titles.map { ChannelHit(a.copy(title=it)) }.matchingChannels("GE TV").map { it.channel.title })
        assertNotEquals(broadcasterKey("ESPN 4"),broadcasterKey("ESPN"))
        assertNotEquals(broadcasterKey("TV Rio"),broadcasterKey("TV SP"))
        assertEquals("sportv2",broadcasterKey("SPORTV 2 HD ³"))
    }

    @Test fun competitionPlacementKeepsTheSameMatchButNeverMergesDifferentSlotsOrReplays() {
        assertEquals("Basquete",event.sport)
        assertEquals("Cruzeiro x Botafogo",event.match)
        assertTrue(event.includes("botafogo nbb"))
        assertEquals(event.key,event.copy(title="Cruzeiro x Botafogo - NBB").key)
        assertNotEquals(event.key,event.copy(stop=20).key)
        assertNotEquals(event.key,event.copy(repeat=true).key)
        assertNotEquals(event.key,event.copy(postponed=true).key)
    }

    @Test fun oldLibraryMixedProfileRequiresConfirmationAndPreservesOriginals() {
        val old = listOf("ESPN","SporTV","TNT","Space","History","History 2").map { saved(it) }
        val all = old + saved("Real series") + saved("Film","movie")
        val state = LibraryUiState(allItems=all,visibleItems=all)
        val favorites = listOf(b) + old.map { checkNotNull(it.asChannel(shelf)) }
        val confirmed = shelf.copy(favorites=favorites, corrections=old.associate { it.reviewKey() to liveOrigin(it.asChannel(shelf)!!.key) })
        fun counts(s:ChannelShelf) = channelProjection(state,s).sections.map { it.entries.size }
        assertEquals(listOf(1,1,7),counts(confirmed))
        assertEquals(listOf(1,7),counts(shelf))
        assertEquals(8,state.allItems.size)
        assertNull(old.first().copy(addonBaseUrl=null).asChannel(shelf))
        assertFalse(saved("Film","movie").reviewable())
        assertFalse(saved("Anime","anime").reviewable())
    }

    @Test fun manualTargetMustBeAvailableAndPreserveKnownOrigin() {
        val original = saved("GE TV")
        val favorites = shelf.copy(favorites=listOf(a,b))
        assertFalse(original.acceptsTarget(favorites,b))
        assertTrue(original.acceptsTarget(favorites,a))
        assertTrue(original.copy(addonBaseUrl=null).acceptsTarget(favorites,b))
        assertFalse(original.copy(addonBaseUrl=null).acceptsTarget(shelf,b))
        assertFalse(original.acceptsTarget(favorites.copy(origins=emptyMap()),a))
    }

    @Test fun undoKeepsStarRemovalDoesNotRestoreStarAndOtherAccountCannotReadIt() {
        val prefs = mutablePreferencesOf()
        val other = LiveSession("B").scope(1)
        val key = saved("GE TV").reviewKey()
        assertTrue(updateReview(prefs,session,key,null,a,1))
        assertFalse(updateReview(prefs,session,key,null,a,2))
        assertNull(prefs[other.corrections])
        assertTrue(LiveLocal.read(prefs,other,2).lists.favorites.isEmpty())
        assertTrue(updateReview(prefs,session,key,liveOrigin(a.key),null,3))
        assertEquals(listOf(a),LiveLocal.read(prefs,session,4).lists.favorites)
        assertTrue(updateReview(prefs,session,key,null,a,5))
        assertTrue(LiveLocal.edit(prefs,session,6) { it.withFavorite(a,false) })
        assertFalse(updateReview(prefs,session,key,null,a,7))
        assertTrue(LiveLocal.read(prefs,session,8).lists.favorites.isEmpty())
    }

    @Test fun validatedCardRemainsActionableBeforeMetaReturns() {
        val item = a.navigate(session,100)
        assertTrue(item.playable(item.eligible(shelf),null))
        assertFalse(item.playable(item.eligible(shelf.copy(scope=session.copy(generation=1))),null))
        assertNull(item.eligible(shelf.copy(origins=mapOf(a.origin to fenix))))
        assertFalse(item.playable(best.copy(resources=emptyList()),null))
        val raw = kotlinx.serialization.json.Json.encodeToString(item)
        assertEquals(item,channelRoute(raw,best.baseUrl,"1","tv"))
        assertNull(channelRoute(raw,fenix.baseUrl,"1","tv"))
        assertNull(channelRoute(raw,best.baseUrl,"1","series"))
        assertEquals(a,LiveTvLists().watched(item.copy(shortcutProfile=1)).recent.single())
    }

    private val api by lazy { mockk<AddonApi>() }
    private fun repo() = MetaRepositoryImpl(mockk<Context> { every { getString(any()) } returns "Episode" },
        api, mockk(relaxed=true),mockk(relaxed=true))
    private fun answer(type:String="tv") = Response.success(MetaResponseDto(meta=MetaDto(id="1",type=type,name="GE TV")))

    @Test fun exactChannelCacheNeverCrossesProfilesOriginsOrSeries() = runBlocking {
        coEvery { api.getMeta(any()) } returns answer()
        val repository = repo()
        assertEquals("GE TV",repository.channelMeta(best,"tv","1","A").meta?.name)
        assertTrue(repository.channelMeta(best,"tv","1","A").cached)
        assertNull(repository.getCachedMeta("series","1"))
        assertNull(repository.channelMeta(fenix,"tv","1","A",true).meta)
        assertNull(repository.channelMeta(best,"tv","1","B",true).meta)
        repository.clearCache()
        assertNull(repository.channelMeta(best,"tv","1","A",true).meta)
        coVerify(exactly=1) { api.getMeta(any()) }
    }

    @Test fun noSeriesFallbackOrSpeculativeSecondOriginWhenChannelMissing() = runBlocking {
        val repository = repo()
        coEvery { api.getMeta(any()) } returns answer("series")
        assertNull(repository.channelMeta(best,"tv","1","A").meta)
        assertNull(repository.channelMeta(best.copy(enabled=false),"tv","1","A").meta)
        assertNull(repository.channelMeta(best.copy(resources=emptyList()),"tv","1","A").meta)
        coVerify(exactly=1) { api.getMeta("https://a.invalid/meta/tv/1.json") }
        coVerify(exactly=1) { api.getMeta(any()) }
    }

    @Test fun slowMetadataDoesNotGateLocalEligibilityAndSharesConcurrentReads() = runBlocking {
        val repository = repo()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        coEvery { api.getMeta(any()) } coAnswers { started.complete(Unit); release.await(); answer() }
        val calls = List(8) { async(start=CoroutineStart.UNDISPATCHED) { repository.channelMeta(best,"tv","1","A") } }
        withTimeout(10000) { started.await() }
        val item = a.navigate(session,100)
        assertTrue(item.playable(item.eligible(shelf),null))
        assertTrue(calls.none { it.isCompleted })
        release.complete(Unit)
        assertTrue(calls.awaitAll().all { it.meta?.name == "GE TV" })
        coVerify(exactly=1) { api.getMeta(any()) }
    }
}
