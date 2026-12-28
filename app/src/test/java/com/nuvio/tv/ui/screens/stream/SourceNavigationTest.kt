package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.components.SourceChipItem
import com.nuvio.tv.ui.components.SourceChipStatus
import org.junit.Assert.*
import org.junit.Test

class SourceNavigationTest {
    private fun source(n: Int) = Stream(
        "Source $n 1080p", null, "Audio PT-BR", "https://example.invalid/$n",
        null, null, null, null, null, "Provider", null, addonSourceKey = "A", responseIndex = n
    )

    @Test fun indicesFollowTheDisplayedOrderAndRestorationCanCrossPages() {
        val catalog = ManualCatalog()
        val view = catalog.project(List(230, ::source), emptyMap())
        val last = view.cards.last().id
        assertEquals(229, view.positionOf(last))
        assertEquals(230, view.pageSize(SourceSurface.CURRENT, 100, last))
        val reordered = view.inNavigationOrder(listOf(last))
        assertEquals(0, reordered.positionOf(last))
        assertEquals(100, reordered.pageSize(SourceSurface.CURRENT, 100, last))
        assertEquals(230, reordered.pageSize(SourceSurface.EPISODE, 100, last))
        assertSame(view.cards.last(), reordered.nearest(last))
        assertEquals(229, view.positionOf(last))
    }

    @Test fun refreshReusesOnlyUnchangedObjectsAndResolvesTiesUpward() {
        val catalog = ManualCatalog()
        val original = List(4, ::source)
        val view = catalog.project(original, emptyMap())
        val fresh = listOf(original[0], original[1].copy(url = null), original[2].copy(), original[3])
        val updated = catalog.project(fresh, emptyMap())
        assertSame(view.cards.first(), updated.cards.first())
        assertSame(fresh[2], updated.cards[2].stream)
        assertSame(updated.cards[0], updated.nearest(updated.cards[1].id, 1))
        assertSame(updated.cards.last(), updated.nearest(null, 200))
        assertEquals(5, catalog.classified)
        assertNull(catalog.project(emptyList(), emptyMap()).nearest(null))
    }

    @Test fun duplicateRowsFromALateBatchRetainSeparateIdsAndReuseEvidence() {
        val catalog = ManualCatalog()
        val first = listOf(source(0), source(1))
        val before = catalog.project(first, emptyMap())
        val tail = listOf(first[0].copy(), source(2))
        val after = catalog.project(first + tail, emptyMap())
        assertEquals(3, catalog.classified)
        assertEquals(4, after.cards.map { it.id }.distinct().size)
        assertSame(before.cards.first(), after.cards.first())
        // The UI sorts by responseIndex. Playback still uses the original batch position.
        assertEquals(listOf(0, 2, 1, 3), after.cards.map { it.position })
        assertSame(tail.first(), after.cards[1].stream)
        assertEquals(1, after.positionOf(catalog.cards[2].id))
    }

    @Test fun loadingAndFailedTabsStayVisibleWithoutInterceptingDirections() {
        val tabs = SourceTabs(listOf("A", "B", "C", "D", "D"), listOf(
            SourceChipItem("B", SourceChipStatus.LOADING),
            SourceChipItem("C", SourceChipStatus.ERROR),
            SourceChipItem("E", SourceChipStatus.LOADING)
        ))
        assertEquals(listOf("A", "B", "C", "D", "E"), tabs.names)
        val visited = mutableListOf<String?>()
        tabs.step("A", right = true, rtl = false) { visited += it }
        tabs.step("D", right = true, rtl = false) { fail("Escaped the list") }
        tabs.step("D", right = true, rtl = true) { visited += it }
        tabs.step("A", right = false, rtl = false) { visited += it }
        assertEquals(listOf("D", "A", null), visited)
    }
}
