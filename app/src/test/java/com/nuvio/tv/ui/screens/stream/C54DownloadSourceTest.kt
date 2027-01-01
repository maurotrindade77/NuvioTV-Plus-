package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.core.debrid.DirectDebridPlayableResult
import com.nuvio.tv.domain.model.ProxyHeaders
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import com.nuvio.tv.domain.model.StreamClientResolve
import com.nuvio.tv.domain.model.StreamDebridCacheState
import com.nuvio.tv.domain.model.StreamDebridCacheStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class C54DownloadSourceTest {
    private val item = StreamScreenUiState(selectorProfile = 1, title = "Arquivo", contentType = "documentary")
    private val request = StreamClientResolve(
        type = "debrid", service = "torbox", isCached = true, infoHash = "a".repeat(40),
        fileIdx = 2, magnetUri = null, sources = null, torrentName = null, filename = null,
        mediaType = null, mediaId = null, mediaOnlyId = null, title = null, season = null,
        episode = null, serviceIndex = null, serviceExtension = null
    )
    private val source = Stream(null, null, null, null, null, null, null, null,
        StreamBehaviorHints(null, null, null, ProxyHeaders(mapOf("X-Fixture" to "private"), null)),
        "test", null, clientResolve = request)
    private val prepared = source.copy(url = "https://cdn.invalid/file", debridResolved = true)

    @Test fun initialSelectorAcceptsCustomTypesAndEpisodesButNotLiveOrSharedRoutes() {
        assertEquals("Arquivo", item.downloadTitle(false))
        for (type in listOf("movie", "anime", "series", "other", "tv", "custom")) {
            assertEquals("Arquivo · T2 E4", item.copy(contentType = type, season = 2, episode = 4).downloadTitle(false))
        }
        for (type in listOf("tv", "Channel", "live", " LiveTV ")) {
            assertFalse(item.copy(contentType = type).useInitialSourceBrowser())
        }
        assertNull(item.copy(channelRoute = true, season = 2, episode = 4).downloadTitle(false))
        assertNull(item.copy(selectorProfile = 0).downloadTitle(false))
        assertNull(item.downloadTitle(true))
    }

    @Test fun directAndUnsupportedEntriesNeverInvokeTheProvider() = runBlocking {
        val ineligible = listOf(
            prepared, source.copy(url = "http://media.invalid/file"),
            source.copy(externalUrl = "https://media.invalid/file"),
            source.copy(clientResolve = request.copy(isCached = false)),
            source.copy(ytId = "video"), source.copy(nzbUrl = "https://media.invalid/nzb"),
            source.copy(behaviorHints = source.behaviorHints?.copy(clearKeys = "protected")),
            source.copy(debridCacheStatus = StreamDebridCacheStatus("torbox", "TorBox", StreamDebridCacheState.NOT_CACHED))
        )
        for (entry in ineligible) {
            assertNull(resolveDownloadSource(entry, null, null, { true }) { _, _, _ -> error("unexpected resolve") })
        }
        assertTrue(source.copy(clientResolve = null, infoHash = request.infoHash).needsDownloadResolve())
    }

    @Test fun confirmedSourceResolvesOnlyItsEpisodeAndDoesNotCarryAddonHeaders() = runBlocking {
        var calls = 0
        val ready = resolveDownloadSource(source, 2, 4, { true }) { selected, season, episode ->
            assertSame(source, selected)
            assertEquals(2, season)
            assertEquals(4, episode)
            calls++
            DirectDebridPlayableResult.Success(prepared)
        }
        assertEquals(1, calls)
        assertEquals(prepared.url, ready?.url)
        assertNull(ready?.clientResolve)
        assertNull(ready?.behaviorHints?.proxyHeaders)
        assertNotNull(source.behaviorHints?.proxyHeaders)
    }

    @Test fun staleOwnerAndUnavailableProviderCannotStartATransfer() = runBlocking {
        assertNull(resolveDownloadSource(source, null, null, { false }) { _, _, _ -> error("stale") })
        var current = true
        assertNull(resolveDownloadSource(source, null, null, { current }) { _, _, _ ->
            current = false
            DirectDebridPlayableResult.Success(prepared)
        })
        assertNull(resolveDownloadSource(source, null, null, { true }) { _, _, _ ->
            DirectDebridPlayableResult.Success(source)
        })
        assertNull(resolveDownloadSource(source, null, null, { true }) { _, _, _ ->
            DirectDebridPlayableResult.NotCached
        })
    }

    @Test fun providerCancellationIsPropagated() {
        assertThrows(CancellationException::class.java) {
            runBlocking { resolveDownloadSource(source, null, null, { true }) { _, _, _ -> throw CancellationException() } }
        }
    }
}
