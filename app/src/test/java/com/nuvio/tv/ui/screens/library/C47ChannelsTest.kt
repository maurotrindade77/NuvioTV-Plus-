package com.nuvio.tv.ui.screens.library

import androidx.datastore.preferences.core.mutablePreferencesOf
import com.nuvio.tv.data.local.*
import com.nuvio.tv.domain.model.*
import com.nuvio.tv.ui.screens.livetv.*
import org.junit.Assert.*
import org.junit.Test

class C47ChannelsTest {
    private val a = LiveChannel(liveOrigin("a"),"tv","id","Notícias HBO 2","A")
    private val b = a.copy(origin=liveOrigin("b"),addon="B")
    private fun entry(type:String) = LibraryEntry("v",type,type,null,background=null,logo=null,description=null,
        releaseInfo=null,imdbRating=null,genres=emptyList(),addonBaseUrl=null)
    @Test fun distinctOriginsIdempotentRemovalAndVisitsStayIndependent() {
        val before = LiveTvLists().watched(a.copy(accessed=8))
        val both = before.withFavorite(a,true).withFavorite(b,true).withFavorite(a,true)
        assertEquals(listOf(b,a),both.favorites)
        val after = both.withFavorite(a,false).withFavorite(a,false)
        assertEquals(listOf(b),after.favorites)
        assertEquals(before.recent,after.recent)
        assertEquals(after,after.withFavorite(a.copy(id="https://example.org"),true))
    }

    @Test fun localDataBoundToOneAccountWithNoSilentClaim() {
        val data = mutablePreferencesOf()
        val alice = LiveSession("A",mapOf(1 to "A1")).scope(1)
        val bob = LiveSession("B",mapOf(1 to "B1")).scope(1)
        assertTrue(LiveLocal.edit(data,alice,5) { it.withFavorite(a,true) })
        assertTrue(LiveLocal.edit(data,bob,5) { it.withFavorite(b,true) })
        assertEquals(listOf(a),LiveLocal.read(data,alice,6).lists.favorites)
        assertEquals(listOf(b),LiveLocal.read(data,bob,6).lists.favorites)
    }

    @Test fun sectionsIndependentOfEmptyVodFiltersAndExternalLists() {
        val shelf = ChannelShelf(favorites=listOf(a,b),writable=true)
        val vod = listOf(entry("movie"),entry("tv"))
        val state = LibraryUiState(visibleItems=vod)
        assertEquals(listOf(SavedKind.MOVIES,SavedKind.SERIES,SavedKind.CHANNELS),
            channelProjection(state,shelf).sections.map { it.kind })
        assertTrue(channelProjection(state.copy(sourceMode=LibrarySourceMode.TRAKT),shelf).channels.isEmpty())
        val filtered = state.copy(selectedTypeTab=LibraryTypeTab("channel",""),selectedGenre="Drama",
            selectedSortOption=LibrarySortOption.ADDED_ASC)
        assertEquals(listOf(b.key,a.key),channelProjection(filtered,shelf).sections.single().entries.map { it.id })
        assertEquals(2,channelProjection(LibraryUiState(),shelf).channels.size)
        assertTrue(channelProjection(filtered,ChannelShelf()).sections.isEmpty())
    }

    @Test fun legacyLinkIsNotRecreatedWhenRemoved() {
        val old = entry("channel")
        val state = LibraryUiState(allItems=listOf(old),visibleItems=listOf(old))
        val empty = ChannelShelf(writable=true)
        val link = channelProjection(state,empty).review.keys.single()
        val after = channelProjection(state,empty.copy(linked=setOf(link)))
        assertTrue(after.review.isEmpty() && after.channels.isEmpty())
        assertEquals(old,state.allItems.single())
    }

    @Test fun scopedSearchIncludesAccentsAliasesAndBothProviders() {
        assertEquals(TvTab.RECENT.ordinal + 1,TvTab.SEARCH.ordinal)
        val hits = TvGuide(1,lists=LiveTvLists(listOf(a),listOf(a,b))).channelIndex()
        listOf("noticias","NOTÍCIAS","hbo2","HBO 2").forEach { assertEquals(2,hits.matchingChannels(it).size) }
        assertTrue(hits.matchingChannels("").isEmpty())
        assertEquals(2000,rememberChannels(List(2200) { ChannelHit(a.copy(id=it.toString())) },hits).size)
    }

    @Test fun remoteIsOptInAndRequiresACompatibleTvCatalog() {
        val tv = CatalogDescriptor(ContentType.TV,id="tv",name="guide",extraRequired=listOf("search"))
        val provider = Addon("A","A",version="1",description=null,logo=null,baseUrl="https://example.org",
            types=emptyList(),resources=emptyList(),catalogs=listOf(tv,tv.copy(id="bad",extraRequired=listOf("search","zip")),
                tv.copy(id="film",rawType="movie"),tv.copy(id="notSearchable",extraRequired=emptyList())))
        val target = searchCatalogs(mapOf(a.origin to provider)).single()
        assertEquals("tv",target.descriptor.id)
        assertFalse(ChannelSearch("x",target).canSubmit)
        assertTrue(ChannelSearch("ab",target).canSubmit)
        assertFalse(ChannelSearch("ab",target,loading=true).canSubmit)
        assertTrue(searchCatalogs(mapOf(a.origin to provider.copy(enabled=false))).isEmpty())
    }
}
