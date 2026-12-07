package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.stream.ManualStreamFilters
import com.nuvio.tv.ui.screens.stream.ManualStreamSelection
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerSourcePanelProjectionTest {
    @Test fun filtersBeforePaginationAndLeavesAutomaticCandidatesAlone() {
        val base = (1..110).map { source("English 720p $it", "Audio: English", "One") }
        val matching = (1..103).map { source("Portuguese 1080p $it", "Áudio: Português", "One") }
        val other = source("Other 1080p", "Áudio: Português", "Two")
        val streams = base + matching + other
        val filters = ManualStreamFilters()
        val original = filters.projectPlayerSources(PlayerUiState(sourceAllStreams = streams, sourceSelectedAddonFilter = "One"))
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

    private fun source(name: String, description: String, addon: String) = Stream(
        name, null, description, "https://fixture.invalid/${name.replace(' ', '-')}", null,
        null, null, null, null, addon, null,
    )
}
