package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.ui.screens.stream.*
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.core.player.StreamFallbackSession
import com.nuvio.tv.ui.screens.stream.ManualStreamFilters
import com.nuvio.tv.ui.screens.stream.ManualStreamSelection
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerSourcePanelProjectionTest {
    @Test fun filtersBeforePaginationAndLeavesAutomaticCandidatesAlone() {
        val base = (1..110).map { source("English 720p $it", "Audio: English", "One") }
        val matching = (1..103).map { source("Portuguese 1080p $it", "Áudio: Português", "One") }
        val other = source("Other 1080p", "Áudio: Português", "Two")
        val streams = base + matching + other
        val filters = ManualStreamFilters()
        val state = MutableStateFlow(PlayerUiState(sourceAllStreams = streams))
        val controller = mockk<PlayerRuntimeController> {
            every { _uiState } returns state
            every { sourceManualFilters } returns filters
        }
        controller.onEvent(PlayerEvent.OnSourceAddonFilterSelected("One"), showPlaybackControls = false)
        val original = state.value
        val filtered = filters.projectPlayerSources(original.copy(sourceManualSelection = ManualStreamSelection("pt", 1080)))
        assertEquals(base.take(100), original.sourceFilteredStreams)
        assertEquals(matching.take(100), filtered.sourceFilteredStreams)
        assertEquals(103, filtered.sourceMatchingCount)
        assertEquals(103, filtered.sourceLanguageOptions.single { it.key == "pt" }.count)
        assertEquals(original.sourceFallbackCandidates(), filtered.sourceFallbackCandidates())
        assertEquals(matching, filters.projectPlayerSources(filtered.copy(sourcePageLimit = 200)).sourceFilteredStreams)
        val empty = filters.projectPlayerSources(filtered.copy(sourceManualSelection = ManualStreamSelection("ja", 1080)))
        assertEquals(emptyList<Stream>(), empty.sourceFilteredStreams)
        assertEquals(0, empty.sourceLanguageOptions.single { it.key == "ja" }.count)
    }

    @Test fun clearAndFilteredPaginationKeepTheExplicitAddonAndLegacyPageForTheNextFallback() {
        val other = source("Other 1080p", "Áudio: Português", "Two")
        val originals = (1..137).map { source("English 720p $it", "Audio: English", "One") }
        val matches = (1..120).map { source("Portuguese 1080p $it", "Áudio: Português", "One") }
        val state = MutableStateFlow(PlayerUiState(sourceAllStreams = listOf(other) + originals + matches))
        val controller = mockk<PlayerRuntimeController> {
            every { _uiState } returns state
            every { sourceManualFilters } returns ManualStreamFilters()
        }

        controller.onEvent(PlayerEvent.OnSourceAddonFilterSelected("One"), showPlaybackControls = false)
        controller.expandSourceFilteredStreamsIfNeeded()
        val automaticPage = (originals + matches).take(200)
        assertEquals(automaticPage, state.value.sourceFallbackCandidates())
        controller.onEvent(PlayerEvent.OnSourceManualFilterSelected(ManualStreamSelection("pt", 1080)), false)
        controller.expandSourceFilteredStreamsIfNeeded()
        assertEquals(matches, state.value.sourceFilteredStreams)
        assertEquals(automaticPage, state.value.sourceFallbackCandidates())

        controller.onEvent(PlayerEvent.OnClearSourceFilters, showPlaybackControls = false)
        assertEquals(other, state.value.sourceFilteredStreams.first())
        assertEquals(automaticPage, state.value.sourceFallbackCandidates())
        controller.expandSourceFilteredStreamsIfNeeded()
        assertEquals(automaticPage, state.value.sourceFallbackCandidates())
        val releases = state.value.sourceFallbackCandidates().map { it.copy(nzbUrl = "${it.url}.nzb", url = null) }
        val selected = releases[107]
        val fallback = StreamFallbackSession(selected, releases, isEnabled = { true })
        assertEquals(releases[108], fallback.next())

        // A deliberate Add-on choice remains meaningful even when Clear already showed All.
        controller.onEvent(PlayerEvent.OnSourceAddonFilterSelected(null), showPlaybackControls = false)
        assertEquals((listOf(other) + originals).take(100), state.value.sourceFallbackCandidates())
    }

    private fun source(name: String, description: String, addon: String) = Stream(
        name, null, description, "https://fixture.invalid/${name.replace(' ', '-')}", null,
        null, null, null, null, addon, null,
    )
    @Test fun c21BatchFocusMatrix() {
        val first = (1..11).map { source("Item $it 720p","Audio eng","A") }
        val late = (12..16).map { source("Item $it 4K","Audio pt-BR","B") }
        var cases = 0
        for (screen in SourceSurface.entries) for (order in SourceOrder.entries)
            for (wide in listOf(true,false)) for (index in 0..15) {
                assertEquals(listOf(SourceField.AUDIO,SourceField.QUALITY,SourceField.ORDER),primaryFields)
                assertEquals(SourceField.entries.toSet(),(primaryFields+extraFields+SourceField.ORIGIN).toSet())
                assertEquals(5,extraFields.size)
                assertEquals(if (wide) 1.15f else 1.35f,fieldWeight(SourceField.ORDER,wide))
                assertEquals(listOf(SourceOrder.BRAZIL,SourceOrder.RESOLUTION,SourceOrder.ORIGINAL,SourceOrder.RESOLUTION_SIZE),SourceOrder.entries.toList())
                val catalog = ManualCatalog()
                val base = catalog.project(first,emptyMap(),order)
                val prior = base.cards.getOrNull(index)?.id
                catalog.anchor()
                val batch = late + first
                val pinned = catalog.project(batch,emptyMap(),order)
                if (prior != null) assertEquals(prior,pinned.cards[index].id)
                val focus = pinned.cards[index]
                assertEquals(true,pinned.pending)
                assertEquals(true,pinned === catalog.project(batch,emptyMap(),order))
                catalog.reorder()
                val sorted = catalog.project(batch,emptyMap(),order)
                val restored = sorted.nearest(focus.id)
                assertEquals(focus.id,restored?.id)
                assertEquals(focus.stream,sorted.page(screen,100,focus.id).single { it.id == focus.id }.stream)
                assertEquals(16,catalog.classified)
                cases++
            }
        assertEquals(384,cases)
    }

    @Test fun c21EligibilityProfileAndRenewedMetadata() {
        val first = source("a","Audio pt","A").copy(addonSourceKey="1")
        val second = first.copy(addonSourceKey="2")
        val checking = first.copy(url=null,infoHash="fixture",debridCacheStatus=
            com.nuvio.tv.domain.model.StreamDebridCacheStatus("test","test",com.nuvio.tv.domain.model.StreamDebridCacheState.CHECKING))
        val catalog = ManualCatalog()
        val original = catalog.project(listOf(first,second,checking),emptyMap(),SourceOrder.BRAZIL)
        assertEquals(false,original.cards.last().eligible)
        val refreshed = first.copy(url=first.url+"?renewed",description="Audio pt-BR")
        val next = catalog.project(listOf(second,refreshed),emptyMap(),SourceOrder.BRAZIL)
        assertEquals(original.cards.first().id,next.cards.first().id)
        assertEquals(1,next.counts.getValue(SourceField.AUDIO)["pt-BR"])
        assertEquals(2,manualOrigins(emptyList(),next.cards,emptyList()).size)
        val order = ManualOrderSession.forProfile(991)
        order.value = SourceOrder.RESOLUTION
        assertEquals(SourceOrder.BRAZIL,ManualOrderSession.forProfile(992).value)
        assertEquals(SourceOrder.RESOLUTION,ManualOrderSession.forProfile(991).value)
        assertEquals(false,isManualVod("tv",false,false))
        assertEquals(false,isManualVod("series",true,true))
        assertEquals(true,isManualVod("tv",true,false))
    }

    @Test fun c21ExplicitHomonymCannotExpandTheOtherInstallationsQueue() {
        val a = source("One","Audio eng","Shared").copy(addonSourceKey="a")
        val b = a.copy(addonSourceKey="b")
        val state = PlayerUiState(sourceAllStreams=listOf(a,b), sourceSelectedAddonFilter="\u0000b",
            sourceFallbackAddonFilter="\u0000b")
        assertEquals(listOf(b),state.sourceFallbackCandidates())
        assertEquals(listOf(b),ManualStreamFilters().projectPlayerSources(state).sourceFilteredStreams)
        val active = com.nuvio.tv.core.network.OriginProgress("a","Shared",com.nuvio.tv.core.network.OriginStatus.SEARCHING)
        val timedOut = active.copy(key="c",status=com.nuvio.tv.core.network.OriginStatus.TIMEOUT)
        val empty = active.copy(key="d",status=com.nuvio.tv.core.network.OriginStatus.EMPTY)
        val failed = active.copy(key="e",status=com.nuvio.tv.core.network.OriginStatus.FAILED)
        val cards = ManualCatalog().project(listOf(b),emptyMap(),SourceOrder.ORIGINAL).cards
        val rows = manualOrigins(listOf(active,timedOut,empty,failed),cards,emptyList())
        assertEquals(listOf(active,timedOut,empty,failed),rows.take(4))
        assertEquals(com.nuvio.tv.core.network.OriginStatus.READY,rows.last().status)
    }

}
