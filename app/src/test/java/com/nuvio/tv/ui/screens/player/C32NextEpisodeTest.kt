package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.local.NextEpisodeThresholdMode
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.domain.model.Video
import org.junit.Assert.*
import org.junit.Test

class C32NextEpisodeTest {
    private val next = NextEpisodeInfo("real-next", 5, 15, "Fixture", null, null, null, true, unairedMessage = null)
    private val state = PlayerUiState(currentVideoId = "playing", nextEpisode = next, contentType = "series")
    private fun entry(s: Int, e: Int, type: String = "outro") = SkipInterval(s.toDouble(), e.toDouble(), type, "introdb")
    private fun show(seconds: Int, vararg markers: SkipInterval, duration: Long = 2_400_000, minutes: Boolean = false) =
        PlayerNextEpisodeRules.shouldShowNextEpisodeCard(seconds * 1000L, duration, markers.toList(),
            if (minutes) NextEpisodeThresholdMode.MINUTES_BEFORE_END else NextEpisodeThresholdMode.PERCENTAGE, 98f, 1f)

    @Test fun sixPositionsAndPostCredits() {
        for (t in listOf(2300, 2340, 2352, 2360, 2395, 2400)) {
            assertEquals(t >= 2352, show(t))
            assertEquals(t >= 2352, show(t, entry(2460, 2520)))
            assertEquals(t >= 2352, show(t, entry(2400, 2500)))
            assertEquals(t >= 2340, show(t, entry(2340, 2400)))
            assertEquals(t >= 2390, show(t, entry(2310, 2350), entry(2350, 2390, "post-credits")))
        }
    }

    @Test fun reachableStartUnknownDurationAndMinuteLimit() {
        val bad = entry(2400, 2500)
        assertFalse(show(2352, bad, duration = 0))
        assertTrue(show(2352, bad))
        assertFalse(show(2339, bad, minutes = true))
        assertTrue(show(2340, bad, minutes = true))
        assertTrue(show(2320, entry(2320, 2490), bad))
        assertFalse(show(2320, entry(2370, 2410), bad))
        assertFalse(show(2375, bad, entry(2310, 2350), entry(2350, 2390, "post-credits")))
    }

    @Test fun realIdentityAndAbsoluteNumbering() {
        fun ep(id: String, season: Int?, n: Int) = Video(id, id, null, null, season = season, episode = n, overview = null)
        val rules = PlayerNextEpisodeRules
        val series = listOf(ep("other", 6, 2), ep("current", 5, 14))
        assertTrue(rules.matchesEpisode(series, "current", 5, 14))
        assertFalse(rules.matchesEpisode(series, "wrong", 5, 14))
        assertFalse(rules.matchesEpisode(series + ep("duplicate", 5, 14), "current", 5, 14))
        assertEquals("other", rules.resolveNextEpisode(series, 5, 14)?.id)
        assertNull(rules.resolveNextEpisode(series, 6, 2))
        assertTrue(rules.matchesEpisode(series, "current", null, 14))
        val anime = listOf(ep("start", null, 8), ep("end", null, 12))
        assertEquals("end", rules.resolveNextEpisode(anime, null, 8)?.id)
    }

    @Test fun unavailableStaleOrRestrictedCannotOpen() {
        assertTrue(state.canChooseNextSources(next.videoId, false, false))
        assertFalse(state.canChooseNextSources("stale", false, false))
        assertFalse(state.canChooseNextSources(next.videoId, true, false))
        assertFalse(state.canChooseNextSources(next.videoId, false, true))
        for (invalid in listOf(state.copy(contentType = "movie"), state.copy(channelRoute = true),
            state.copy(contentType = "cloud"), state.copy(nextEpisode = next.copy(hasAired = false)),
            state.copy(nextEpisode = next.copy(available = false)), state.copy(nextEpisode = null),
            state.copy(currentVideoId = next.videoId), state.copy(postPlayMode = PostPlayMode.StillWatching(next)))) {
            assertFalse(invalid.canChooseNextSources(next.videoId, false, false))
        }
    }

    @Test fun heldPickerWinsOverCountdownAndNaturalCompletion() {
        for (mode in StreamAutoPlayMode.entries) for (auto in listOf(true, false)) for (group in listOf(true, false)) {
            val original = state.copy(streamAutoPlayMode = mode, streamAutoPlayNextEpisodeEnabled = auto,
                streamAutoPlayPreferBingeGroupForNextEpisode = group)
            assertEquals(!auto, original.copy(playbackEnded = true).confirmNextOnEnd(true))
            for (overlay in listOf(PostPlayMode.AutoPlay(next, searching = true), PostPlayMode.AutoPlay(next, countdownSec = 1))) {
                val held = original.copy(postPlayMode = overlay).holdForManualNext(next.videoId)
                assertTrue(held.showEpisodesPanel && held.showEpisodeStreams)
                assertNull(held.postPlayMode)
                assertEquals("playing", held.currentVideoId)
                val ended = held.copy(playbackEnded = true)
                assertFalse(ended.confirmNextOnEnd(true))
                assertFalse(shouldResetPostPlayStateAfterPlaybackEnded(ended, false))
                assertTrue(ended.copy(showEpisodesPanel = false, showEpisodeStreams = false).confirmNextOnEnd(true))
                assertFalse(held.copy(showEpisodesPanel = false, showEpisodeStreams = false).confirmNextOnEnd(true))
            }
        }
    }
}
