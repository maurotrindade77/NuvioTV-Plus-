package com.nuvio.tv.ui.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.data.local.*
import com.nuvio.tv.domain.model.*
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

@HiltViewModel
internal class ChannelSectionModel @Inject constructor(private val store: ChannelFavorites) : ViewModel() {
    val shelf = store.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(0, 0), ChannelShelf())

    fun active(expected: ChannelShelf) = expected.scope == store.current() && shelf.value == expected

    fun review(expected: ChannelShelf, entry: LibraryEntry, item: LiveChannel?, failed: () -> Unit) {
        if (!active(expected) || !entry.reviewable()) return
        if (item != null && !entry.acceptsTarget(expected, item)) return failed()
        viewModelScope.launch {
            if (!store.review(expected, entry.reviewKey(), item) && store.current() == expected.scope) failed()
        }
    }

    fun change(expected: ChannelShelf, item: LiveChannel, link: String?, failed: () -> Unit) {
        if (!active(expected)) return
        viewModelScope.launch {
            if (!store.set(expected.scope, item, link != null, link) && store.current() == expected.scope) failed()
        }
    }
}

internal data class ChannelProjection(
    val sections: List<SavedSection>,
    val channels: Map<String, LiveChannel>,
    val review: Map<String, LibraryEntry>,
)

// Only an explicit decision can reclassify an ambiguous record. Preserve the cloud entry.
internal fun LibraryEntry.reviewable() = savedKind == SavedKind.SERIES &&
    type.trim().lowercase() in setOf("tv", "series", "show") && !mediaCategory.equals("anime", true)

internal fun LibraryEntry.reviewKey() = liveOrigin(addonBaseUrl.orEmpty() + "\u0000" + posterKey)

internal fun LibraryEntry.asChannel(shelf: ChannelShelf): LiveChannel? =
    shelf.resolve(addonBaseUrl, type, id, name)?.takeIf { shelf.origins[it.origin]?.acceptsChannel(it) == true }

internal fun LibraryEntry.acceptsTarget(shelf: ChannelShelf, item: LiveChannel): Boolean {
    val original = addonBaseUrl?.takeIf(String::isNotBlank)?.let(::liveOrigin)
    return (original == null || original == item.origin) && shelf.origins[item.origin]?.acceptsChannel(item) == true &&
        (asChannel(shelf)?.key == item.key || shelf.favorites.any { it.key == item.key })
}

internal fun LibraryEntry.inVod(shelf: ChannelShelf) = savedKind != SavedKind.CHANNELS &&
    (shelf.corrections.isEmpty() || !reviewable() || reviewKey() !in shelf.corrections)

internal fun channelProjection(state: LibraryUiState, shelf: ChannelShelf): ChannelProjection {
    val local = state.sourceMode == LibrarySourceMode.LOCAL
    val selected = state.selectedTypeTab?.key
    val include = selected == "channel" || (local && (selected == null || selected == LibraryTypeTab.ALL_KEY))
    val vod = when {
        selected == "channel" -> emptyList()
        local -> state.visibleItems.filter { it.inVod(shelf) }
        else -> state.visibleItems
    }
    if (!include) return ChannelProjection(savedSections(vod), emptyMap(), emptyMap())
    val ordered = when (state.selectedSortOption) {
        LibrarySortOption.ADDED_ASC -> shelf.favorites.asReversed()
        LibrarySortOption.TITLE_ASC -> shelf.favorites.sortedBy { it.title.lowercase() }
        LibrarySortOption.TITLE_DESC -> shelf.favorites.sortedByDescending { it.title.lowercase() }
        else -> shelf.favorites
    }
    val channels = ordered.associateBy { it.key }
    // Ephemeral presentation only. No URLs, trackable movie IDs or recent visits.
    val cards = ordered.map {
        LibraryEntry(it.key, "channel", it.title, null, background = null, logo = null,
            description = null, releaseInfo = null, imdbRating = null, genres = emptyList(), addonBaseUrl = null)
    }
    val sections = savedSections(vod + cards)
    val review = if (local && shelf.writable) state.allItems.asSequence()
        .filter { it.savedKind == SavedKind.CHANNELS }
        .associateBy { liveOrigin(it.addonBaseUrl.orEmpty() + "\u0000" + it.posterKey) }
        .filterKeys { it !in shelf.linked }
        else emptyMap()
    return ChannelProjection(sections, channels, review)
}
