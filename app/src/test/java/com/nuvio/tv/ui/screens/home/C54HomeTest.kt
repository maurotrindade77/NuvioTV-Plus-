package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.domain.model.PLACEHOLDER_IMAGE_URL
import org.junit.Assert.*
import org.junit.Test

class C54HomeTest {
    private val source = HomeRow.PlaceholderCatalog(
        "catalog", "row", "id", "Fixture", "https://example.invalid",
        "top", "destaques", "movie", "Destaques · Filmes"
    )

    private val original = placeholderPresentation(source, 0, true, emptyMap())
    private val previous = mapOf(source to original)

    @Test fun sameSourceKeepsSkeletonsAndTheirFocusIndexes() {
        val current = placeholderPresentation(source.copy(), 0, true, previous)
        assertSame(original, current)
        assertTrue(current.isLoading)
        assertEquals(8, current.items.list.size)
        assertEquals(List(8) { "row_$it" }, current.items.list.map { it.key })
        assertTrue(current.items.list.all { it.imageUrl == PLACEHOLDER_IMAGE_URL })
        val first = buildCarouselRowLookups(listOf(original))
        val next = buildCarouselRowLookups(listOf(current), first)
        assertSame(first.activeItemKeysByRow["row"], next.activeItemKeysByRow["row"])
        assertSame(first.itemIdentitiesByRow["row"], next.itemIdentitiesByRow["row"])
    }

    @Test fun rowMotionAndSuffixChangesRefreshOnlyTheContainer() {
        val moved = placeholderPresentation(source, 4, false, previous)
        assertSame(original.items, moved.items)
        assertEquals(4, moved.globalRowIndex)
        assertEquals("Destaques", moved.title)
        assertEquals(0, original.globalRowIndex)
        assertEquals("Destaques · Filmes", original.title)
        assertEquals(placeholderPresentation(source, 4, false, emptyMap()), moved)
    }

    @Test fun stableRowKeyAloneCannotShareAcrossProvidersOrCatalogs() {
        listOf(
            source.copy(addonBaseUrl = "https://other.invalid"),
            source.copy(addonId = "other"),
            source.copy(catalogId = "next"),
            source.copy(apiType = "series"),
            source.copy(catalogKey = "new"),
            source.copy(displayTitle = "Top movies")
        ).forEach { changed ->
            val current = placeholderPresentation(changed, 0, true, previous)
            assertNotSame(original.items, current.items)
            assertEquals(placeholderPresentation(changed, 0, true, emptyMap()), current)
        }
    }

    @Test fun loadedRowsReplaceAllWaitingIdentities() {
        val before = buildCarouselRowLookups(listOf(original))
        val card = original.items.list.first()
        val ready = original.copy(
            isLoading = false,
            items = com.nuvio.tv.ui.util.StableList(listOf(card.copy(
                key = "loaded",
                payload = (card.payload as ModernPayload.Catalog).copy(itemId = "456")
            )))
        )
        val current = buildCarouselRowLookups(listOf(ready), before)
        assertEquals(buildCarouselRowLookups(listOf(ready)), current)
        assertEquals(setOf("456"), current.activeCatalogItemIds.set)
        assertEquals(setOf("loaded"), current.activeItemKeysByRow["row"])
        assertEquals(8, before.activeCatalogItemIds.set.size)
    }
}
