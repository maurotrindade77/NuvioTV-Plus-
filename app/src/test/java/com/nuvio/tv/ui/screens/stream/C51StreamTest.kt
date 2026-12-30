package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.Subtitle
import org.junit.Assert.*
import org.junit.Test

class C51StreamTest {
    private fun stream(key: String, text: String?) = Stream(
        null, null, text, "https://fixture.invalid/$key", null, null, null, null,
        null, "Same provider", null, addonSourceKey = key
    )

    // C50's per-card values as a reference, independent of the compact projection.
    private fun values(c: SourceCard) = with(c.tags) {
        mapOf(
            SourceField.ORIGIN to setOf(c.origin),
            SourceField.AUDIO to audio.ifEmpty { setOf(if (conflict) "uncertain" else "unknown") },
            SourceField.QUALITY to setOf(quality),
            SourceField.SUBTITLE to subs.ifEmpty { setOf("unknown") },
            SourceField.TYPE to types.ifEmpty { setOf("unknown") },
            SourceField.IMAGE to image.ifEmpty { setOf("unknown") },
            SourceField.CODEC to codecs.ifEmpty { setOf("unknown") },
            SourceField.FORMAT to formats.ifEmpty { setOf("unknown") }
        )
    }

    @Test fun everyCombinationKeepsDisjunctiveCountsAndOptionOrder() {
        val batch = listOf(
            stream("a", "Dual Audio POB / ENG | Legenda PT-BR | 1080p WEB-DL HEVC HDR10"),
            stream("b", "Áudio JPN | Legenda ENG | 4K H.264 SDR MKV"),
            stream("c", null),
            stream("d", "1080p HDR10 | Audio POB").copy(url = null)
        )
        val catalog = ManualCatalog()
        val all = catalog.project(batch, emptyMap()).cards
        val values = all.map(::values)
        val choices = values.first().mapValues { it.value.first() }
        val fields = SourceField.entries
        for (mask in 0 until (1 shl fields.size)) {
            val criteria = choices.filterKeys { mask and (1 shl it.ordinal) != 0 }
            val view = catalog.project(batch, criteria)
            fun matches(index: Int, skip: SourceField?) =
                criteria.all { (field, key) -> field == skip || key in values[index].getValue(field) }
            assertEquals(all.filterIndexed { i, _ -> matches(i, null) }, view.cards)
            assertEquals(all.filterIndexed { i,c -> c.eligible && matches(i, SourceField.ORIGIN) }
                .map { it.origin }.toSet(), view.eligibleOrigins)
            for (field in fields) {
                val expected = linkedMapOf<String?, Int>(null to 0)
                criteria[field]?.let { expected[it] = 0 }
                for (index in all.indices) {
                    val count = if (matches(index, field)) 1 else 0
                    expected[null] = expected.getValue(null) + count
                    for (key in values[index].getValue(field)) {
                        expected[key] = (expected[key] ?: 0) + count
                    }
                }
                assertEquals(expected.toList(), view.counts.getValue(field).toList())
            }
        }
        assertEquals(batch.size, catalog.classified)
    }

    @Test fun normalizationKeepsLanguageOrderAndIgnoresLinks() {
        val original = stream("a", "Áudio POB | Legendas JPN | https://fixture.invalid/4K").copy(
            name = "1080p", title = "1080P",
            subtitles = listOf("JPN", "ENG").map { Subtitle(it, "https://fixture.invalid/$it", it, "fixture", null) }
        )
        val tags = SourceClassifier.read(original)
        assertEquals("1080p", tags.quality)
        assertEquals(setOf("pt-BR"), tags.audio)
        assertEquals(listOf("ja", "en"), tags.subs.toList())
        assertEquals("unknown", SourceClassifier.read(stream("a", "SD").copy(qualityValue = 720)).quality)
    }

    @Test fun lateBatchesPreserveFocusAndClearOutdatedCounts() {
        val c = ManualCatalog()
        val rows = List(300) { stream("b", "1080p").copy(url = "https://fixture.invalid/$it") }
        val first = c.project(rows, emptyMap())
        val anchor = first.cards.last().id
        val grown = listOf(stream("a", "4K")) + rows
        val next = c.project(grown, emptyMap()).inNavigationOrder(first.cards.map { it.id })
        assertEquals(299, next.positionOf(anchor))
        assertSame(grown[300], next.cards[299].stream)
        val counts = next.counts.getValue(SourceField.QUALITY)
        assertEquals(301, counts[null])
        assertEquals(300, counts["1080p"])
        assertEquals(1, counts["2160p"])
        val empty = c.project(emptyList(), mapOf(SourceField.QUALITY to "720p"))
        assertEquals(listOf(null to 0, "720p" to 0), empty.counts.getValue(SourceField.QUALITY).toList())
    }
}
