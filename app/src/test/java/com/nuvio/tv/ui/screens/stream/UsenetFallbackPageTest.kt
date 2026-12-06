package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.core.player.StreamFallbackSession
import com.nuvio.tv.domain.model.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsenetFallbackPageTest {
    @Test
    fun `C07 restricts fallback to the selected addon page until expansion`() {
        val ordered = (0..101).map { release(it) }
        val all = listOf(release(103, addon = "Other")) + ordered
        val page = UsenetFallbackPage().onSearchResult(all, "NZB")
        val selected = ordered[99]
        val c08 = StreamFallbackSession(selected, groupStreamsByProvider(all.forAddon("NZB")), isEnabled = { true })
        assertEquals(ordered[100], c08.next())

        val restored = StreamFallbackSession(selected, page.alternatives(all), isEnabled = { true })
        assertNull(restored.next())
        val expanded = StreamFallbackSession(selected, page.more().alternatives(all), isEnabled = { true })
        assertEquals(ordered[100], expanded.next())
        assertEquals(ordered[101], expanded.next())
        assertNull(expanded.next())
    }

    @Test
    fun `visual projection does not change the historical grouping or outcomes ordering`() {
        val english = release(1, provider = "A")
        val portuguese = release(2, provider = "B", label = "Dublado")
        val all = listOf(portuguese, english)
        val page = UsenetFallbackPage().onSearchResult(all, "NZB")
        val filtered = ManualStreamFilters().project(all, "NZB", ManualStreamSelection(language = "@dubbed"))
        assertEquals(listOf(portuguese), filtered.matching)
        assertEquals(listOf(english, portuguese), page.alternatives(all))
        assertEquals(all, page.onStreamDetails(all, "NZB", groupByProvider = false).alternatives(all))
    }

    private fun release(index: Int, addon: String = "NZB", provider: String = "Index", label: String? = null) =
        Stream(name = "Release $index", title = "Release $index", description = label, url = null, ytId = null,
            infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null, addonName = addon,
            addonLogo = null, pluginSourceName = provider, nzbUrl = "https://fixture.invalid/$index.nzb")
}
