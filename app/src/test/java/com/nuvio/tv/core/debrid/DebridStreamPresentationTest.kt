package com.nuvio.tv.core.debrid

import com.nuvio.tv.data.local.DebridSettingsDataStore
import com.nuvio.tv.data.local.StreamBadgeSettingsDataStore
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.DebridSettings
import com.nuvio.tv.domain.model.DebridStreamEncode
import com.nuvio.tv.domain.model.DebridStreamPreferences
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamClientResolve
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test

class DebridStreamPresentationTest {
    private val formatter = DebridStreamFormatter(DebridStreamTemplateEngine())
    private val presentation = DebridStreamPresentation(
        dataStore = mockk<DebridSettingsDataStore>(relaxed = true),
        streamBadgeSettingsDataStore = mockk<StreamBadgeSettingsDataStore>(relaxed = true),
        formatter = formatter
    )
    private val settings = DebridSettings(
        enabled = true,
        torboxApiKey = "key",
        streamPreferences = DebridStreamPreferences(excludedEncodes = listOf(DebridStreamEncode.AVC)),
        streamNameTemplate = "{stream.resolution} {stream.quality} {stream.encode}",
        streamDescriptionTemplate = "{stream.filename}"
    )

    @Test
    fun `formats filtered debrid streams with the facts computed while filtering`() {
        val passthrough = Stream(
            name = "Regular",
            title = "Movie",
            description = null,
            url = "https://example.com/movie.mkv",
            ytId = null,
            infoHash = null,
            fileIdx = null,
            externalUrl = null,
            behaviorHints = null,
            addonName = "Addon",
            addonLogo = null
        )
        val debridStreams = listOf(
            debridStream("Movie.2023.1080p.WEB-DL.DDP5.1.x265-GRP.mkv"),
            debridStream("Movie.2023.2160p.BluRay.Remux.DV.HDR.HEVC.DTS-HD.MA-SGF.mkv"),
            debridStream("Movie.2023.720p.WEBRip.AAC.x264-GRP.mkv"),
            debridStream("Movie.2023.1440p.HDTV.HDR.AV1.mkv")
        )

        val result = presentation.apply(
            groups = listOf(AddonStreams(addonName = "Addon", addonLogo = null, streams = debridStreams + passthrough)),
            settings = settings,
            includeBadgeMatches = false
        ).single().streams

        val expectedDebrid = DirectDebridStreamFilter.applyPreferences(debridStreams, settings)
            .map { formatter.format(it, settings) }
        assertEquals(expectedDebrid + passthrough, result)
        assertEquals(
            setOf("1080p WEB-DL HEVC", "2160p BluRay REMUX HEVC", "1440p HDTV AV1"),
            result.dropLast(1).map { it.name }.toSet()
        )
    }

    @Test
    fun `manual projection restores interleaving only for survivors of real debrid filtering`() {
        val ordinary = debridStream("One").copy(clientResolve = null, url = "https://example.invalid/1")
        val original = listOf(
            ordinary,
            debridStream("Movie.1080p.WEB-DL.x265.mkv"),
            ordinary.copy(url = "https://example.invalid/2"),
            debridStream("Movie.720p.WEBRip.x264.mkv"),
            debridStream("Movie.2160p.BluRay.HEVC.mkv")
        ).mapIndexed { index, stream -> stream.copy(addonSourceKey = "a", responseIndex = index) }
        val presented = presentation.apply(
            listOf(AddonStreams("Addon", null, original)), settings, includeBadgeMatches = false
        ).single().streams
        assertEquals(listOf(0, 2), presented.takeLast(2).map { it.responseIndex })
        val view = com.nuvio.tv.ui.screens.stream.ManualCatalog().project(presented, emptyMap())
        assertEquals(listOf(0, 1, 2, 4), view.cards.map { it.stream.responseIndex })
        view.cards.forEach { assertEquals(it.stream, presented[it.position]) }
    }

    private fun debridStream(filename: String): Stream = Stream(
        name = "TB cached",
        title = "Movie",
        description = filename,
        url = null,
        ytId = null,
        infoHash = null,
        fileIdx = null,
        externalUrl = null,
        behaviorHints = null,
        addonName = "Addon",
        addonLogo = null,
        clientResolve = StreamClientResolve(
            type = "debrid",
            infoHash = filename.hashCode().toString(),
            fileIdx = 0,
            magnetUri = null,
            sources = null,
            torrentName = filename,
            filename = filename,
            mediaType = "movie",
            mediaId = "tt1",
            mediaOnlyId = "tt1",
            title = "Movie",
            season = null,
            episode = null,
            service = "torbox",
            serviceIndex = 0,
            serviceExtension = null,
            isCached = true
        )
    )
}
