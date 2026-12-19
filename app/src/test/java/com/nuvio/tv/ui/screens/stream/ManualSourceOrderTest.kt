package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBadge
import com.nuvio.tv.domain.model.StreamBehaviorHints
import org.junit.Assert.*
import org.junit.Test

class ManualSourceOrderTest {
    private fun file(key: String, index: Int, quality: String, language: String) = Stream(
        name = "$key$index $quality", title = null, description = "Audio $language",
        url = "https://example.invalid/$index", ytId = null, infoHash = null, fileIdx = null,
        externalUrl = null, behaviorHints = null, addonName = "Shared", addonLogo = null,
        addonSourceKey = key, responseIndex = index
    )

    private val a1 = file("a", 0, "720p", "eng")
    private val a2 = file("a", 1, "4K", "pt-BR")
    private val a3 = file("a", 2, "1080p", "eng")
    private val b1 = file("b", 0, "4K", "eng")
    private val b2 = file("b", 1, "720p", "pt-BR")
    private val order = listOf("a", "b")

    @Test fun threeSurfacesPreserveOrderAndActualPlayerIndices() {
        for (surface in SourceSurface.entries) {
            val catalog = ManualCatalog()
            val partial = catalog.project(listOf(b2, b1), emptyMap(), order)
            val focused = partial.cards.first().id
            val input = listOf(b2, b1, a2, a3, a1)
            val all = catalog.project(input, emptyMap(), order)
            val active = catalog.cards[input.indexOf(a2)].id
            assertEquals(active, all.cards[1].id)
            assertEquals(focused, all.cards[3].id)
            assertEquals(b1, all.nearest(focused)?.stream)
            fun check(expected: List<Stream>, criteria: Criteria) {
                val view = catalog.project(input, criteria, order)
                val page = view.page(surface, 100, focused)
                assertEquals(expected, page.map { it.stream })
                page.forEach { assertSame(it.stream, input[it.position]) }
                assertEquals(a2 in expected, page.any { it.id == active })
                assertEquals(5, catalog.classified)
            }
            val a = mapOf(SourceField.ORIGIN to "a")
            val english = a + (SourceField.AUDIO to "en")
            val full = listOf(a1, a2, a3, b1, b2)
            check(full, emptyMap())
            check(listOf(a1, a3), english)
            check(listOf(a3), english + (SourceField.QUALITY to "1080p"))
            check(listOf(a1, a3), english)
            check(full.take(3), a)
            check(full, emptyMap())
            check(listOf(a1, a3, b1), english - SourceField.ORIGIN)
        }
    }

    @Test fun lateBadgesMissingRowsAndReloadDoNotPinEarlierResults() {
        val catalog = ManualCatalog()
        val other = file("x", 0, "720p", "eng")
        val first = catalog.project(listOf(other, b2, a3, a2), emptyMap(), order)
        val prior = first.cards.first().id
        val changed = a2.copy(badges = listOf(StreamBadge("HDR", tagStyle = StreamBadge.STYLE_LABEL)),
            description = "Audio pt-BR · Legenda eng")
        val next = catalog.project(listOf(other, b2, a3, changed, a1), emptyMap(), order)
        assertEquals(listOf(a1, changed, a3, b2, other), next.cards.map { it.stream })
        assertEquals(prior, next.cards[1].id)
        assertEquals("HDR", next.cards[1].stream.badges.single().name)
        val reload = listOf(a3.copy(responseIndex = 0), a1.copy(responseIndex = 1))
        assertEquals(reload, catalog.project(reload.reversed(), emptyMap(), order).cards.map { it.stream })
    }

    @Test fun displayTextRejectsCredentialsAndSizesRequirePositiveBytes() {
        val name = "A very long movie name ".repeat(12) + "2026.mkv"
        val hints = StreamBehaviorHints(null, null, null, null, videoSize = 1000, filename = "movies/$name")
        val file = a1.copy(behaviorHints = hints)
        assertEquals(name, file.manualFileName())
        assertEquals(1000L, file.manualSize(true))
        assertNull(file.manualSize(false))
        assertNull(file.copy(behaviorHints = hints.copy(videoSize = 0)).manualSize(true))
        assertNull(file.copy(behaviorHints = hints.copy(videoSize = -1)).manualSize(true))
        assertEquals("Useful\nMovie", safeSourceText("Useful\nMovie\nMovie\nCookie: session=hidden"))
        for (secret in listOf("https://example.invalid/x.mkv", "Authorization: Bearer hidden",
            "track.ts?key=hidden", "X-Api-Key: secret", "token=secret", "magnet:?xt=urn")) {
            assertNull(file.copy(behaviorHints = hints.copy(filename = secret)).manualFileName())
        }
    }
}
