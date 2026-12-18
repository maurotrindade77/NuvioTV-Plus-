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
    @Test fun c22IndividualSizesAreStableAndOnlyBreakResolutionTies() {
        fun item(name: String, size: Long?=null) = stream(name,"Pack 110 GB").copy(
            behaviorHints=com.nuvio.tv.domain.model.StreamBehaviorHints(null,null,null,null,videoSize=size))
        val a=item("A 1080p",300L)
        val b=item("B 1080p",300L)
        val c=item("C 1080p",400L)
        val d=item("D 4K")
        val e=item("E 1080p")
        val f=item("F 1080p",-2L)
        val g=item("G 720p",800L)
        val h=item("H 4K",9999L).copy(url=null)
        assertEquals(listOf(d,c,a,b,e,f,g,h),ManualCatalog().project(
            listOf(h,e,g,a,b,f,c,d),emptyMap(),SourceOrder.RESOLUTION_SIZE).cards.map { it.stream })
    }

    @Test fun c22CountsAndStepsBeforePaging() {
        val sizes = listOf(10,2,2,30,5,18,15,12)
        val partial = listOf(3,1,0,10,2,6,5,4)
        val keys = sizes.indices.map { "k$it" }
        val criteria = mapOf(SourceField.AUDIO to "pt-BR", SourceField.QUALITY to "1080p")
        val catalog = ManualCatalog()
        val all = sizes.flatMapIndexed { index,n ->
            List(n) { i -> stream("Show 1080p","Audio POB",if(index < 2) "Todos" else "Example")
                .copy(addonSourceKey=keys[index],url="https://example.invalid/$index/$i") }
        }
        val selected = catalog.project(all,criteria + (SourceField.ORIGIN to keys[6]),SourceOrder.BRAZIL)
        assertEquals(94,selected.counts.getValue(SourceField.ORIGIN)[null])
        assertEquals(15,selected.cards.size)
        fun steps(view: SourceView, expected: List<Int>) {
            for (rtl in listOf(true,false)) {
                val order = listOf(0)+expected
                for ((left,right) in order.zipWithNext()) {
                    assertEquals(right,neighborOrigin(keys,keys.getOrNull(left-1),view.eligibleOrigins,!rtl,rtl))
                    assertEquals(left,neighborOrigin(keys,keys[right-1],view.eligibleOrigins,rtl,rtl))
                }
                assertEquals(null,neighborOrigin(keys,null,view.eligibleOrigins,rtl,rtl))
                assertEquals(null,neighborOrigin(keys,keys[order.last()-1],view.eligibleOrigins,!rtl,rtl))
            }
        }
        steps(selected,(1..8).toList())
        val checking = com.nuvio.tv.domain.model.StreamDebridCacheStatus("test","test",
            com.nuvio.tv.domain.model.StreamDebridCacheState.CHECKING)
        val batch = all.map { row ->
            val index = keys.indexOf(row.addonSourceKey)
            when {
                row.url!!.substringAfterLast('/').toInt() >= partial[index] -> row.copy(name="Show 720p")
                index == 1 -> row.copy(url=null,debridCacheStatus=checking)
                else -> row
            }
        }
        val filtered = catalog.project(batch,criteria,SourceOrder.BRAZIL)
        assertEquals(31,filtered.cards.size)
        assertEquals(30,filtered.cards.count { it.eligible })
        assertEquals(partial,keys.map { filtered.counts.getValue(SourceField.ORIGIN)[it] ?: 0 })
        steps(filtered,listOf(1,4,5,6,7,8))
        assertEquals(1,neighborOrigin(keys,keys[2],filtered.eligibleOrigins,false,false))
        assertEquals(4,neighborOrigin(keys,keys[2],filtered.eligibleOrigins,true,false))
        steps(catalog.project(batch.map { if (it.addonSourceKey==keys[7]) it.copy(url=null) else it },
            criteria,SourceOrder.BRAZIL),listOf(1,4,5,6,7))
        steps(catalog.project(batch.map { if (it.debridCacheStatus!=null) it.copy(url="https://example.invalid/renewed") else it },
            criteria,SourceOrder.BRAZIL),listOf(1,2,4,5,6,7,8))
        val many = List(500) { all[it%94].copy(url="https://example.invalid/$it") }
        val view = catalog.project(many,emptyMap(),SourceOrder.ORIGINAL)
        assertEquals(500,view.page(SourceSurface.CURRENT,100,view.cards.last().id).size)
        assertEquals(null,neighborOrigin(emptyList(),null,emptySet(),true,false))
    }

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

    @Test fun c21EvidenceDistinguishesListsAndNegations() {
        fun read(description: String) = SourceClassifier.read(stream("Release",description))
        for (alias in listOf("pt-BR","pt_BR","pt.BR","PTBR","POB")) {
            assertEquals(setOf("pt-BR","ja"), read("Áudio: $alias / JPN · Subs PT-PT").audio)
        }
        for (invalid in listOf("JPN · Legenda PT-BR","Subs PT-BR","Não dublado em PT-BR",
            "Sem áudio PTBR","Dublado","Multi","Dual","BR","🇧🇷","Filme.PT-BR.mkv","https://example.invalid/pt-BR")) {
            assertEquals(invalid,false,"pt-BR" in read(invalid).audio)
        }
        assertEquals(setOf("pt-BR"),read("JPN · Legenda PT-BR").declaredSubs)
        assertEquals(setOf("ja"),read("JPN · Legenda PT-BR").audio)
        assertEquals(setOf("pt","pt-AO","pt-PT","pt-BR") - "pt",
            read("Áudio: pt / pt-AO,pt-PT + POB").audio)
        assertEquals(setOf("pt"),read("Audio por").audio)
        assertEquals(setOf("dual"),read("Dual áudio").types)
        assertEquals(setOf("multi"),read("Multi audio").types)
        assertEquals(false,"pt-BR" in SourceClassifier.read(stream("PT-BR","",addon="PT-BR").copy(title="PT-BR")).audio)
        val parsed = mockk<StreamClientResolveParsed>(relaxed=true) {
            every { languages } returns listOf("pt-PT")
        }
        val raw = mockk<StreamClientResolveRaw> { every { this@mockk.parsed } returns parsed }
        val resolve = mockk<StreamClientResolve> { every { this@mockk.stream } returns StreamClientResolveStream(raw) }
        val fixture = stream("1080p","Áudio PT-BR").copy(clientResolve=resolve)
        assertEquals(true,SourceClassifier.read(fixture).conflict)
        assertEquals(false,"pt-BR" in SourceClassifier.read(fixture).audio)
        every { parsed.languages } returns listOf("por","eng")
        assertEquals(setOf("en","pt-BR"),SourceClassifier.read(fixture).audio)
    }

    @Test fun c21QualityKeepsDimensionsAndScanSeparate() {
        fun read(name: String) = SourceClassifier.read(stream(name,""))
        for ((name,height) in mapOf("4K" to "2160p","QHD" to "1440p","1440p60" to "1440p",
            "1920 X 1080i50" to "1080i","1920 × 1080p59.94" to "1080p","Full HD" to "1080p",
            "FHD" to "1080p","720p" to "720p","1920 x 800" to "other","3840×1600" to "other",
            "1080p 4K" to "uncertain","1080i 1080p" to "uncertain","480p" to "480p")) {
            assertEquals(name,height,read(name).quality)
        }
        for (name in listOf("HD","UHD","SD","2K","DTS-HD MA","4Kbps","10800 kbps","Sem 4K","720pX")) {
            assertEquals(name,"unknown",read(name).quality)
        }
        val fixture = read("1080p WEB DL H.265 Dolby Vision HDR10+ 10bit")
        assertEquals(setOf("WEB-DL"),fixture.formats)
        assertEquals(setOf("H.265"),fixture.codecs)
        assertEquals(setOf("Dolby Vision","HDR10+"),fixture.image)
        assertEquals(setOf("10 bit"),fixture.depth)
        assertEquals(setOf("H.264","AV1"),read("AVC x264 H.264 AV1").codecs)
        assertEquals(emptySet<String>(),read("file.ts").formats)
        assertEquals(emptySet<String>(),read("file.ts").image)
    }

    @Test fun c21SameOrderAndDisjunctiveCountsAcrossScreens() {
        val a = stream("A 1080p","Áudio PT-BR e JPN · Legenda PT-BR","Zulu")
        val b = stream("B 4K","Áudio original JPN · Legenda PT-BR","Alpha")
        for (surface in SourceSurface.entries) {
            val catalog = ManualCatalog()
            val batch = listOf(b,a)
            fun project(vararg filters: Pair<SourceField,String>, order: SourceOrder = SourceOrder.BRAZIL) =
                catalog.project(batch,mapOf(*filters),order)
            fun show(view: SourceView) = view.page(surface,100,null).map { it.stream }
            assertEquals(listOf(a,b),show(project()))
            assertEquals(batch,show(project(order=SourceOrder.RESOLUTION)))
            assertEquals(batch,show(project(order=SourceOrder.ORIGINAL)))
            val br = SourceField.AUDIO to "pt-BR"
            val uhd = SourceField.QUALITY to "2160p"
            assertEquals(listOf(a),show(project(br)))
            assertEquals(listOf(b),show(project(SourceField.AUDIO to "ja",uhd,SourceField.SUBTITLE to "pt-BR")))
            val empty = project(br,uhd)
            assertEquals(emptyList<Stream>(),show(empty))
            assertEquals(1,empty.counts.getValue(SourceField.QUALITY)["1080p"])
            assertEquals(0,empty.counts.getValue(SourceField.AUDIO)["pt-BR"])
            assertEquals(1,empty.counts.getValue(SourceField.AUDIO)["ja"])
            assertEquals(2,project().counts.getValue(SourceField.AUDIO)[null])
            assertEquals(2,catalog.classified)
        }
    }

    @Test fun c21PageAndFocusAcrossAllBatches() {
        val all = (1..201).map { stream("#$it 1080p",if (it == 137) "Audio POB" else "Audio eng")
            .copy(url="https://fixture.invalid/$it") }
        for (surface in SourceSurface.entries) {
            val c = ManualCatalog()
            for (count in listOf(0,1,100,101,137,201)) {
                val view = c.project(all.take(count),emptyMap(),SourceOrder.ORIGINAL)
                assertEquals(if (surface.paged) minOf(count,100) else count,view.page(surface,100,null).size)
                for (index in listOf(98,99,100,136,200).filter { it<count }) {
                    val id = view.cards[index].id
                    assertEquals(id,view.page(surface,100,id)[index].id)
                }
            }
            val input = all.take(137)
            val last = c.project(input,emptyMap(),SourceOrder.ORIGINAL).cards.last().id
            assertEquals(last,c.project(input,emptyMap(),SourceOrder.BRAZIL).cards.first().id)
            assertEquals(last,c.project(input,emptyMap(),SourceOrder.ORIGINAL).page(surface,100,last)[136].id)
            val batch = all.take(105)+all.takeLast(3).map { it.copy(description="Audio POB") }
            val filtered = c.project(batch,mapOf(SourceField.AUDIO to "en"),SourceOrder.BRAZIL)
            assertEquals(105,filtered.cards.size)
            assertEquals(if (surface.paged) 100 else 105,filtered.page(surface,100,null).size)
            assertEquals(105,filtered.page(surface,200,null).size)
        }
    }

}
