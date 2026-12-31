package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import org.junit.Assert.*
import org.junit.Test

class C54StreamTest {
    private fun source(id: Int, origin: String = "origin") = Stream(
        "Source $id", null, "Audio POB | 1080p", "https://fixture.invalid/$id?t=1",
        null, null, null, null, null, "Same provider", null, addonSourceKey = origin, responseIndex = id
    )

    @Test fun earlierAndInterleavedResultsKeepFocusAndUseFreshObjectsAcrossPages() {
        val original = List(210) { source(it) }
        val catalog = ManualCatalog()
        val first = catalog.project(original, emptyMap())
        val focus = first.cards[201].id
        val next = original.reversed().map { it.copy() }.toMutableList()
        next.add(0, source(201, "other"))
        next.add(100, source(25, "other"))
        val view = catalog.project(next, emptyMap()).inNavigationOrder(first.cards.map { it.id })
        assertEquals(201, view.positionOf(focus))
        assertEquals(212, view.pageSize(SourceSurface.CURRENT, 100, focus))
        assertEquals(212, catalog.classified)
        assertEquals(212, view.cards.map { it.id }.toSet().size)
        view.cards.forEach { assertSame(next[it.position], it.stream) }
        assertEquals(first.cards.map { it.id }, view.cards.take(210).map { it.id })
        assertSame(first.cards[201].tags, view.nearest(focus)?.tags)
    }

    @Test fun removalAndReinsertionDoNotRecycleRetiredIds() {
        val catalog = ManualCatalog()
        val original = List(5) { source(it) }
        val before = catalog.project(original, emptyMap())
        val removed = before.cards[2].id
        val kept = original.filterIndexed { index, _ -> index != 2 }.reversed()
        val after = catalog.project(kept, emptyMap())
        assertEquals(-1, after.positionOf(removed))
        assertEquals(before.cards.filterNot { it.id == removed }.map { it.id }, after.cards.map { it.id })
        val restored = catalog.project(original, emptyMap())
        assertEquals(-1, restored.positionOf(removed))
        assertEquals(6, catalog.classified)
    }

    @Test fun duplicateOccurrencesAreConsumedOnceAndInOrder() {
        val catalog = ManualCatalog()
        val a = source(7)
        val b = source(5)
        catalog.project(listOf(a, b, a.copy()), emptyMap())
        val previous = catalog.cards
        val grown = listOf(b.copy(), a.copy(), a, a.copy())
        catalog.project(grown, emptyMap())
        assertEquals(listOf(previous[1].id, previous[0].id, previous[2].id), catalog.cards.take(3).map { it.id })
        assertEquals(4, catalog.cards.map { it.id }.toSet().size)
        assertEquals(2, catalog.classified)
        assertSame(previous.first().tags, catalog.cards.last().tags)
    }

    @Test fun replacementsUseStableIdentityEvenWhenSomeRowsMove() {
        val catalog = ManualCatalog()
        val old = listOf(source(3), source(7), source(23))
        catalog.project(old, emptyMap())
        val first = catalog.cards
        val refreshed = old[0].copy(url = "https://fixture.invalid/3?t=2", description = "4K")
        val current = listOf(old[1], refreshed, source(8))
        val view = catalog.project(current, mapOf(SourceField.QUALITY to "2160p"))
        assertEquals(first[0].id, view.cards.single().id)
        assertSame(refreshed, view.cards.single().stream)
        assertEquals(1, view.cards.single().position)
        assertEquals(first[1].id, catalog.cards[0].id)
        assertFalse(catalog.cards[2].id in first.map { it.id })
        assertEquals(5, catalog.classified)
    }

    @Test fun exactMatchCannotBeStolenByAnEarlierReplacement() {
        val catalog = ManualCatalog()
        val old = source(12)
        val original = catalog.project(listOf(old, source(19)), emptyMap()).cards.first()
        val fresher = old.copy(url = "https://fixture.invalid/12?t=2")
        catalog.project(listOf(fresher, old.copy()), emptyMap())
        assertEquals(original.id, catalog.cards.last().id)
        assertNotEquals(original.id, catalog.cards.first().id)
        assertSame(fresher, catalog.cards.first().stream)
    }
}
