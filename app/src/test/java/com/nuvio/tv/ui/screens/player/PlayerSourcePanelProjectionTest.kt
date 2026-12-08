package com.nuvio.tv.ui.screens.player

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
}
