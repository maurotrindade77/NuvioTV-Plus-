package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CachedSourceRefreshCandidateTest {
    private val failedUrl = "https://cdn.example.com/dld/old?token=expired"
    private val expected = CachedSourceIdentity(
        addonName = "Torrents",
        streamName = "4K",
        infoHash = null,
        filename = null,
        bingeGroup = null
    )

    private fun stream(
        name: String = "4K",
        url: String? = null,
        infoHash: String? = null,
        addonName: String = "Torrents",
        filename: String? = null,
        fileIdx: Int? = null,
        debridResolved: Boolean = false
    ) = Stream(
        name = name,
        title = null,
        description = null,
        url = url,
        ytId = null,
        infoHash = infoHash,
        fileIdx = fileIdx,
        externalUrl = null,
        behaviorHints = filename?.let {
            StreamBehaviorHints(notWebReady = null, bingeGroup = null, countryWhitelist = null, proxyHeaders = null, filename = it)
        },
        addonName = addonName,
        addonLogo = null,
        debridResolved = debridResolved
    )

    @Test
    fun torrentThatNeedsDebridResolveIsACandidate() {
        val torrent = stream(infoHash = "abc")

        assertEquals(torrent, findCachedSourceRefreshCandidate(listOf(torrent), failedUrl, expected))
    }

    @Test
    fun preparedDebridStreamWithTheFailedUrlIsStillACandidate() {
        val prepared = stream(url = failedUrl, infoHash = "abc", debridResolved = true)

        assertEquals(prepared, findCachedSourceRefreshCandidate(listOf(prepared), failedUrl, expected))
    }

    @Test
    fun addonStreamWithTheFailedUrlIsSkipped() {
        val same = stream(url = failedUrl)

        assertNull(findCachedSourceRefreshCandidate(listOf(same), failedUrl, expected))
    }

    @Test
    fun sameTorrentWinsOverAnotherStreamWithTheSameName() {
        val other = stream(infoHash = "other")
        val same = stream(name = "4K HDR", infoHash = "abc", filename = "Movie.mkv")

        val candidate = findCachedSourceRefreshCandidate(
            listOf(other, same),
            failedUrl,
            expected.copy(infoHash = "ABC", filename = "Movie.mkv")
        )

        assertEquals(same, candidate)
    }

    @Test
    fun otherAddonIsNeverACandidate() {
        val other = stream(url = "https://other.example/new.mkv", addonName = "Other")

        assertNull(findCachedSourceRefreshCandidate(listOf(other), failedUrl, expected))
    }

    @Test
    fun startupRejectionCanRefreshAnUnsignedLink() {
        for (status in listOf(401, 403, 404, 410)) {
            assertTrue(shouldRefreshPlaybackLink(status, playbackStarted = false, hasExpiryHint = false))
            assertFalse(shouldRefreshPlaybackLink(status, playbackStarted = true, hasExpiryHint = false))
            assertTrue(shouldRefreshPlaybackLink(status, playbackStarted = true, hasExpiryHint = true))
        }
        for (status in listOf(400, 429, 500, 503)) {
            assertFalse(shouldRefreshPlaybackLink(status, playbackStarted = false, hasExpiryHint = true))
        }
        assertFalse(shouldRefreshPlaybackLink(null, playbackStarted = false, hasExpiryHint = false))
    }

    @Test
    fun uniqueMatchingSourceCanProvideANewUnsignedUrl() {
        val fresh = stream(url = "https://cdn.example.com/new/file.mkv")
        val other = stream(name = "720p", url = "https://cdn.example.com/other.mkv")

        assertEquals(fresh, findCachedSourceRefreshCandidate(listOf(other, fresh), "https://cdn.example.com/old/file.mkv", expected))
        assertNull(findCachedSourceRefreshCandidate(listOf(other), failedUrl, expected))
    }

    @Test
    fun ambiguousMatchingNamesDoNotSwitchSource() {
        val first = stream(url = "https://cdn.example.com/first.mkv")
        val second = stream(url = "https://cdn.example.com/second.mkv")

        assertNull(findCachedSourceRefreshCandidate(listOf(first, second), failedUrl, expected))
    }

    @Test
    fun matchingNameCannotReplaceDifferentTorrentOrOtherFileFromSameTorrent() {
        val wrongHash = stream(infoHash = "other", fileIdx = 1)
        val wrongFile = stream(infoHash = "abc", fileIdx = 2)
        val identity = expected.copy(infoHash = "abc", fileIdx = 1)

        assertNull(findCachedSourceRefreshCandidate(listOf(wrongHash, wrongFile), failedUrl, identity))
    }

    @Test
    fun matchingNameCannotReplaceAStreamWithDifferentKnownFilename() {
        val differentFile = stream(url = "https://cdn.example.com/other.mkv", filename = "Other.mkv")

        assertNull(findCachedSourceRefreshCandidate(listOf(differentFile), failedUrl, expected.copy(filename = "Movie.mkv")))
    }
}
