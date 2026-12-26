package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import org.junit.Assert.*
import org.junit.Test

class NavigationOrderTest {
    private fun batch(origin: String, count: Int) = List(count) { i ->
        Stream("720p", null, null, "https://example.invalid/$origin/$i", null, null, null, null,
            null, "Same", null, addonSourceKey = origin, responseIndex = i)
    }

    @Test fun earlierInstallationsStayBelowBrowsedRowsThroughTheLastBatch() {
        val order = listOf("a", "b", "c")
        for (surface in SourceSurface.entries) {
            val catalog = ManualCatalog()
            val c = batch("c", 6)
            val b = batch("b", 140)
            val a = batch("a", 12)
            val initial = catalog.project(c, emptyMap(), order)
            val selected = initial.cards[1].id
            val pin = initial.cards.map { it.id }
            val second = catalog.project(b + c, emptyMap(), order).inNavigationOrder(pin)
            assertEquals(selected, second.cards[1].id)
            val final = a + c + b
            val standard = catalog.project(final, emptyMap(), order)
            val view = standard.inNavigationOrder(pin)
            assertEquals(c + a + b, view.cards.map { it.stream })
            assertEquals(selected, view.page(surface, 100, selected)[1].id)
            assertEquals(13, view.nearest(selected)?.position)
            view.cards.forEach { assertSame(final[it.position], it.stream) }
            assertEquals(a + b + c, standard.inNavigationOrder(emptyList()).cards.map { it.stream })
            assertEquals(standard.counts, view.counts)
        }
    }

    @Test fun liveRowsKeepDuplicateOccurrencesAndUseCurrentPlaybackPositions() {
        val first = batch("live", 3)
        val previous = first + first.first()
        val keys = streamRows(previous, emptyList()).map { it.key }
        val fresh = batch("earlier", 20) + previous
        val rows = streamRows(fresh, keys)
        assertEquals(keys, rows.take(keys.size).map { it.key })
        assertEquals(24, rows.map { it.key }.distinct().size)
        assertEquals(21, rows[1].position)
        rows.forEach { assertSame(fresh[it.position], it.stream) }
    }

    @Test fun removalAndUnavailableRowsCannotResurrectOldUrls() {
        val catalog = ManualCatalog()
        val rows = batch("b", 4)
        val ids = catalog.project(rows, emptyMap()).cards.map { it.id }
        val refreshed = rows[3].copy(url = rows[3].url + "?token=rotated")
        val input = batch("a", 3) + rows[1].copy(url = null) + rows[2] + refreshed
        val view = catalog.project(input, emptyMap()).inNavigationOrder(ids)
        assertFalse(view.cards.any { it.id == ids.first() })
        val target = requireNotNull(view.nearest(ids[1], 1))
        // Both the removed row and the one that lost its URL have lost their old IDs.
        // The remaining two rows now occupy slots 0 and 1, with fresh playback data.
        assertSame(rows[2], view.cards[0].stream)
        assertEquals(ids[3], target.id)
        assertSame(refreshed, target.stream)
        assertTrue(target.eligible)
        assertSame(input[target.position], target.stream)
        assertEquals(input.size, view.cards.map { it.id }.distinct().size)
    }
}
