package com.nuvio.tv.ui.screens.library

import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.domain.model.LibrarySourceMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SavedSectionsTest {
    @get:Rule val main = MainDispatcherRule()

    private fun entry(type: String, id: String) = LibraryEntry(
        id, type, id, null, background = null, logo = null, description = null,
        releaseInfo = "2026", imdbRating = null, genres = listOf("Drama"), addonBaseUrl = null
    )

    @Test fun groupsOnlyVisibleItemsInFixedOrderWithoutSortingOrDroppingAny() {
        val items = listOf(entry("channel", "1"), entry("series", "1"), entry("movie", "9"),
            entry("anime", "2"), entry("movie", "1"), entry("custom", "3"))
        val groups = savedSections(items)
        assertEquals(SavedKind.entries.toList(), groups.map { it.kind })
        assertEquals(listOf("9","1"), groups.first().entries.map { it.id })
        assertEquals(listOf("1","2"), groups[1].entries.map { it.id })
        assertEquals(listOf(items.first()), groups[2].entries)
        assertEquals(items.size, groups.sumOf { it.entries.size })
        assertEquals(items.toSet(), groups.flatMap { it.entries }.toSet())
    }

    @Test fun onlyNonemptySectionsIncludeAHeadingAndTheExactFocusOffset() {
        assertTrue(savedSections(emptyList()).isEmpty())
        val movies = entry("movie", "1")
        val channel = entry("channel", "1")
        val groups = savedSections(listOf(channel, movies))
        assertEquals(listOf(SavedKind.MOVIES, SavedKind.CHANNELS), groups.map { it.kind })
        assertEquals(mapOf("movie:1" to 4, "channel:1" to 6), groups.posterPositions(3))
        assertEquals(7, groups.posterPositions(4)[channel.posterKey])
        assertEquals(4, savedSections(listOf(channel)).posterPositions(3)[channel.posterKey])
    }

    @Test fun ambiguousTvAndAnimeRespectActualMediaType() {
        assertEquals(SavedKind.MOVIES, entry("movie","a").copy(mediaCategory = "anime").savedKind)
        assertEquals(SavedKind.SERIES, entry("series","a").copy(mediaCategory = "anime").savedKind)
        assertEquals(SavedKind.SERIES, entry(" TV ","a").savedKind)
        assertEquals(SavedKind.CHANNELS, entry("TV","a").copy(mediaCategory = "channel").savedKind)
        assertEquals(SavedKind.CHANNELS, entry("ChAnNeL","a").savedKind)
        assertEquals(SavedKind.OTHER, entry("unmapped","a").savedKind)
    }

    @Test fun libraryFiltersSortAndRemovalFeedOnlySavedItems() = runTest {
        val f = LibraryViewModelTestFixture()
        f.source.value = LibrarySourceMode.LOCAL
        val sport = entry("channel", "Sport").copy(genres = listOf("Sport"))
        f.items.value = listOf(sport, entry("movie", "Zulu"), entry("series", "Bravo"), entry("movie", "Alpha"))
        runCurrent()
        val vm = f.viewModel
        vm.onSelectSortOption(LibrarySortOption.TITLE_ASC)
        runCurrent()
        fun groups() = savedSections(vm.uiState.value.visibleItems)
        assertEquals(listOf("Alpha", "Zulu"), groups().first().entries.map { it.name })
        vm.onSelectGenre("Drama")
        runCurrent()
        assertEquals(listOf(SavedKind.MOVIES, SavedKind.SERIES), groups().map { it.kind })
        vm.onSelectGenre(null)
        vm.onSelectTypeTab(LibraryTypeTab("channel", "Canais"))
        runCurrent()
        assertEquals(listOf("Sport"), groups().single().entries.map { it.name })
        f.items.value = f.items.value - sport
        runCurrent()
        assertTrue(groups().isEmpty())
        vm.onSelectTypeTab(LibraryTypeTab.All)
        runCurrent()
        assertEquals(2, groups().size)
    }
}
