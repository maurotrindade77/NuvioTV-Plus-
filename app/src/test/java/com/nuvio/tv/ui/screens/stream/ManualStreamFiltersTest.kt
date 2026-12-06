package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBadge
import com.nuvio.tv.domain.model.StreamClientResolve
import com.nuvio.tv.domain.model.StreamClientResolveParsed
import com.nuvio.tv.domain.model.StreamClientResolveRaw
import com.nuvio.tv.domain.model.StreamClientResolveStream
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test

class ManualStreamFiltersTest {
    @Test fun `structured language and resolution take precedence over conflicting release text`() {
        val parsed = mockk<StreamClientResolveParsed> {
            every { resolution } returns "1920x1080"
            every { languages } returns listOf("eng")
        }
        val raw = mockk<StreamClientResolveRaw> { every { this@mockk.parsed } returns parsed }
        val resolve = mockk<StreamClientResolve> { every { this@mockk.stream } returns StreamClientResolveStream(raw) }
        val fixture = stream("4K", "PT-BR · Dublado").copy(clientResolve = resolve)
        val filters = ManualStreamFilters()
        assertEquals(listOf(fixture), filters.project(listOf(fixture), null, ManualStreamSelection("en", 1080)).matching)
        assertEquals(emptyList<Stream>(), filters.project(listOf(fixture), null, ManualStreamSelection("pt", 2160)).matching)
    }
    @Test fun `common addon text distinguishes explicit audio labels from languages and resolutions`() {
        val dub = stream("Nuvio 4K", "Dublado")
        val pt = stream("Show 1080p", "Áudio: Português")
        val dual = stream("Show.720p.DUAL.WEB-DL", "Dual áudio")
        val subtitled = stream("Original Sin 480p", "Legendado")
        val unknown = stream("Show HDR Dolby Vision REMUX HEVC DTS-HD 2024", "https://example.test/2160p?audio=pt-BR")
        val ambiguous = stream("720p 1080p", "Fonte")
        val inputs = listOf(dub, pt, dual, subtitled, unknown, ambiguous)
        val filters = ManualStreamFilters()
        fun matching(language: String? = null, height: Int? = null) =
            filters.project(inputs, null, ManualStreamSelection(language, height)).matching
        assertEquals(listOf(dub), matching("@dubbed", 2160))
        assertEquals(listOf(pt), matching("pt"))
        assertEquals(listOf(dual), matching("@dual", 720))
        assertEquals(listOf(subtitled), matching("@subbed", 480))
        assertEquals(emptyList<Stream>(), matching("@original"))
        assertEquals(listOf(unknown, ambiguous), matching(height = ManualStreamFilters.UNKNOWN_HEIGHT))
        assertEquals(inputs, matching())
    }

    @Test fun `counts use the other selection and matching occurs before view pagination`() {
        val early = (0..103).map { stream("720p #$it", "Legendado", addon = "A") }
        val match = stream("4K #104", "[Português] · Dublado", addon = "A")
        val other = stream("4K #105", "[Português] · Dublado", addon = "B")
        val list = early + match + other
        val filters = ManualStreamFilters()
        val selected = ManualStreamSelection("pt", 2160)
        val result = filters.project(list, "A", selected)
        assertEquals(listOf(match), result.matching.take(100))
        assertEquals(mapOf(null to 1, "@dubbed" to 1, "pt" to 1), result.languages.associate { it.key to it.count })
        assertEquals(mapOf(null to 1, 2160 to 1), result.heights.associate { it.key to it.count })

        // New snapshots arrive with badges and resolution data while the owner's choices stay active.
        val updated = list.map { it.copy(addonLogo = "fixture") } + stream("1080p #106", "[Português]", addon = "A")
        val newResult = filters.project(updated, "A", selected)
        assertEquals(listOf(match.copy(addonLogo = "fixture")), newResult.matching)
        assertEquals(mapOf(null to 2, 2160 to 1, 1080 to 1), newResult.heights.associate { it.key to it.count })
        val noMatch = filters.project(early, "A", selected)
        assertEquals(emptyList<Stream>(), noMatch.matching)
        assertEquals(0, noMatch.languages.single { it.key == "pt" }.count)
        assertEquals(0, noMatch.heights.single { it.key == 2160 }.count)
        assertEquals(list, filters.project(list, null, ManualStreamSelection()).matching)
    }

    @Test fun `subtitle language and negated labels do not claim an audio language or dubbing`() {
        val subtitled = stream("Channel 1080p", "Legendado em PT-BR")
        val unknown = stream("Channel 1080p", "Não dublado")
        val sources = listOf(subtitled, unknown)
        val filters = ManualStreamFilters()
        assertEquals(listOf(subtitled), filters.project(sources, null, ManualStreamSelection("@subbed")).matching)
        assertEquals(listOf(unknown), filters.project(sources, null, ManualStreamSelection(ManualStreamFilters.UNKNOWN_LANGUAGE)).matching)
        assertEquals(emptyList<Stream>(), filters.project(sources, null, ManualStreamSelection("pt")).matching)
    }

    @Test fun `late badge results keep new source metadata and the selected projection`() {
        val earlier = stream("Channel 720p", "English")
        val latest = earlier.copy(name = "Channel 1080p", description = "Áudio: Português", badges = listOf(StreamBadge("Cached")))
        val presented = latest.withPresentedBadges(earlier.copy(badges = listOf(StreamBadge("Favorite"))))
        assertEquals(listOf("Cached", "Favorite"), presented.badges.map { it.name })
        val filters = ManualStreamFilters()
        val selection = ManualStreamSelection("pt", 1080)
        assertEquals(emptyList<Stream>(), filters.project(listOf(earlier), null, selection).matching)
        assertEquals(listOf(presented), filters.project(listOf(presented), null, selection).matching)
    }

    private fun stream(name: String, description: String, addon: String = "Example") = Stream(
        name = name, title = null, description = description, url = "https://example.test/unused", ytId = null,
        infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null, addonName = addon, addonLogo = null,
    )
}
