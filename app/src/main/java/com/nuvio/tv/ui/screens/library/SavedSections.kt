package com.nuvio.tv.ui.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.ui.theme.NuvioTheme

internal enum class SavedKind(val title: Int) {
    MOVIES(R.string.nav_movies),
    SERIES(R.string.nav_series),
    CHANNELS(R.string.library_channels),
    OTHER(R.string.library_other)
}

private fun kind(value: String?) = when (value?.trim()?.lowercase()) {
    "movie", "film" -> SavedKind.MOVIES
    // In saved metadata 'tv' is a series alias. A live catalog's type is not an item's type.
    "series", "tv", "show", "anime" -> SavedKind.SERIES
    "channel", "live", "livetv", "tvchannel" -> SavedKind.CHANNELS
    else -> SavedKind.OTHER
}

internal val LibraryEntry.savedKind: SavedKind
    get() {
        val primary = kind(type)
        val category = kind(mediaCategory)
        return when {
            category == SavedKind.CHANNELS -> category
            primary == SavedKind.OTHER -> category
            else -> primary // An anime movie is still a movie.
        }
    }

internal val LibraryEntry.posterKey get() = "$type:$id"

internal data class SavedSection(val kind: SavedKind, val entries: List<LibraryEntry>)

// Preserve the selected list, filters and stable sort inside each section.
// The caller projects only favorites into this list.
internal fun savedSections(visibleItems: List<LibraryEntry>): List<SavedSection> {
    val grouped = visibleItems.groupBy { it.savedKind }
    return SavedKind.entries.mapNotNull { kind -> grouped[kind]?.let { SavedSection(kind, it) } }
}

internal fun List<SavedSection>.posterPositions(leadingRows: Int) = buildMap {
    var index = leadingRows
    for (section in this@posterPositions) {
        index++ // Full-width, non-focusable section heading.
        for (entry in section.entries) put(entry.posterKey, index++)
    }
}

internal fun LazyGridScope.savedLibraryItems(
    sections: List<SavedSection>,
    poster: @Composable (LibraryEntry) -> Unit
) {
    sections.forEach { section ->
        item(key = "section-${section.kind}", span = { GridItemSpan(maxLineSpan) }, contentType = "heading") {
            Row(
                modifier = Modifier.fillMaxWidth().semantics { heading() },
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(section.kind.title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = NuvioTheme.colors.TextPrimary
                )
                Text(
                    section.entries.size.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = NuvioTheme.colors.TextSecondary
                )
            }
        }
        items(section.entries, key = { it.posterKey }, contentType = { "poster" }) { poster(it) }
    }
}
