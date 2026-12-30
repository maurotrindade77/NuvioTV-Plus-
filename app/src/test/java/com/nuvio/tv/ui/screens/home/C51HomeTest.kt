package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.stableItemKey
import org.junit.Assert.*
import org.junit.Test

class C51HomeTest {
    private val settings = ModernHomePresentationInput(
        homeRows = emptyList(), catalogRows = emptyList(),
        continueWatchingItems = emptyList(), upcomingItems = emptyList(),
        useLandscapePosters = false, showCatalogTypeSuffix = true,
        showFullReleaseDate = true, showImdbRatings = true, localeTag = "pt-BR"
    )

    private fun item(id: String) = MetaPreview(
        id = id, type = ContentType.MOVIE, name = id, poster = null, posterShape = PosterShape.POSTER,
        background = null, logo = "logo-$id", description = null, releaseInfo = "2024",
        imdbRating = null, genres = emptyList()
    )

    private fun row(vararg ids: String) = CatalogRow(
        addonId = "fixture", addonName = "Fixture", addonBaseUrl = "https://example.invalid",
        catalogId = "new", catalogName = "Novidades", type = ContentType.MOVIE,
        items = ids.map(::item)
    )

    private fun build(
        source: CatalogRow,
        old: ModernCatalogRowBuildCacheEntry? = null,
        index: Int = 0,
        input: ModernHomePresentationInput = settings
    ) = catalogPresentation(source, catalogRowKey(source), index, input, old,
        if (input.localeTag == "pt-BR") "Filme" else "Movie", "Série")

    @Test fun movedRowsReuseOnlyTheItemIndexesAndKeepTheGlobalOrderFresh() {
        val first = build(row("1", "2"))
        val stale = build(row("3").copy(catalogId = "old"), index = 1).mappedRow
        val before = buildCarouselRowLookups(listOf(first.mappedRow, stale))
        val moved = build(first.source, first, index = 1).mappedRow
        val next = listOf(build(row("4").copy(catalogId = "newer")).mappedRow, moved)
        val actual = buildCarouselRowLookups(next, before)
        assertEquals(buildCarouselRowLookups(next), actual)
        assertSame(before.activeItemKeysByRow[moved.key], actual.activeItemKeysByRow[moved.key])
        assertSame(before.itemIdentitiesByRow[moved.key], actual.itemIdentitiesByRow[moved.key])
        assertEquals(setOf("4", "1", "2"), actual.activeCatalogItemIds.set)
    }

    @Test fun duplicateOccurrencesSurviveInsertionAndContraction() {
        val first = build(row("a", "a", "b"))
        val prev = first.mappedRow.items
        val key = first.mappedRow.key
        val second = build(row("c", "a", "a"), first)
        assertSame(prev[0], second.mappedRow.items[1])
        assertSame(prev[1], second.mappedRow.items[2])
        assertEquals(second.source.stableItemKey(item("a"), 1), second.mappedRow.items[2].key)
        val current = build(row("a"), second)
        val before = buildCarouselRowLookups(listOf(first.mappedRow))
        val after = buildCarouselRowLookups(listOf(current.mappedRow), before)
        assertEquals(listOf("movie:a"), after.itemIdentitiesByRow[key]?.list)
        assertEquals(1, after.activeItemKeysByRow[key]?.size)
        assertEquals(3, before.activeItemKeysByRow[key]?.size)
    }

    @Test fun changingPageStatusReusesCardsButNotTheOldLoadingState() {
        val first = build(row("a"))
        assertSame(first, build(first.source, first))
        val second = build(first.source.copy(isLoading = true), first)
        assertTrue(second.mappedRow.isLoading)
        assertSame(first.mappedRow.items, second.mappedRow.items)
    }

    @Test fun enrichmentPreservesTheOriginalArtworkButAnUnrelatedAddonDoesNot() {
        val first = build(row("a", "b"))
        val updated = first.source.copy(items = listOf(item("a").copy(logo = "replacement"), item("b")))
        val second = build(updated, first)
        assertEquals("replacement", second.mappedRow.items[0].heroPreview.logo)
        assertEquals("logo-a", second.mappedRow.items[0].heroPreview.frozenLogoUrl)
        assertSame(first.mappedRow.items[1], second.mappedRow.items[1])
        val other = build(updated.copy(addonBaseUrl = "https://other.invalid"), second)
        assertEquals("replacement", other.mappedRow.items[0].heroPreview.frozenLogoUrl)
    }

    @Test fun dateAndLocaleChangesInvalidateTheCardPresentation() {
        val first = build(row("a"))
        val date = build(first.source, first, input = settings.copy(showFullReleaseDate = false))
        assertNotSame(first.mappedRow.items[0], date.mappedRow.items[0])
        val english = build(first.source, first, input = settings.copy(localeTag = "en"))
        assertEquals("Movie", english.mappedRow.items[0].heroPreview.contentTypeText)
    }

    @Test fun rotatingRowRetainsOnlyItsCurrentCardsAndFocusKeys() {
        var entry = build(row("seed"))
        var lookup = buildCarouselRowLookups(listOf(entry.mappedRow))
        repeat(60) { page ->
            val ids = List(20) { "$page-$it" }
            entry = build(row(*ids.toTypedArray()), entry)
            val rows = listOf(entry.mappedRow)
            lookup = buildCarouselRowLookups(rows, lookup)
            assertEquals(buildCarouselRowLookups(rows), lookup)
            assertEquals(ids.toSet(), lookup.activeCatalogItemIds.set)
            assertEquals(20, entry.mappedRow.items.size)
        }
    }
}
