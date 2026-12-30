package com.nuvio.tv.ui.screens.detail

import com.nuvio.tv.data.local.AudioLanguageOption
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.Video
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class C51DetailTest {
    private fun episode(s: Int, n: Int, poster: String? = null) = Video(
        id = "tt123:$s:$n", title = "Episode $n", released = null, thumbnail = null,
        season = s, episode = n, overview = null, seasonPoster = poster
    )

    private val base = Meta(
        id = "tt123", type = ContentType.SERIES, name = "Example", poster = null,
        posterShape = PosterShape.POSTER, background = null, logo = null, description = null,
        releaseInfo = null, imdbRating = null, genres = emptyList(), runtime = null,
        director = emptyList(), cast = emptyList(), videos = listOf(episode(1, 1), episode(2, 1)),
        country = null, awards = null, language = null, links = emptyList()
    )
    private val richer = base.copy(description = "Full description")

    @Test fun fastCacheRendersOnlyFinalResult() = runTest {
        var requests = 0
        val result = resolveDetailPresentation(base, { true }, { error("Extra settings read") }, { fail() }) {
            requests++
            delay(50)
            richer
        }
        assertSame(richer, result)
        assertEquals(50L, testScheduler.currentTime)
        assertEquals(1, requests)
    }

    @Test fun slowEnrichmentDoesNotBlockFirstUsableSeriesOrRepeatLookup() = runTest {
        val displays = mutableListOf<Long>()
        var requests = 0
        val result = resolveDetailPresentation(base, { true }, { true }, {
            assertSame(base, it)
            displays += testScheduler.currentTime
        }) {
            requests++
            delay(2500)
            richer
        }
        assertEquals(listOf(200L), displays)
        assertEquals(2500L, testScheduler.currentTime)
        assertSame(richer, result)
        assertEquals(1, requests)
    }

    @Test fun settingsForOriginalLanguagePreserveEnrichmentOrder() = runTest {
        assertTrue(waitsForOriginalLanguage(AudioLanguageOption.ORIGINAL, null))
        assertTrue(waitsForOriginalLanguage("pt", AudioLanguageOption.ORIGINAL))
        assertFalse(waitsForOriginalLanguage(AudioLanguageOption.DEVICE, "pt"))
        assertSame(richer, resolveDetailPresentation(base, { true }, { false }, { fail() }) {
            delay(750)
            richer
        })
    }

    @Test fun cancellationStopsLookupOnNavigation() = runTest {
        var cancelled = false
        val job = launch {
            resolveDetailPresentation(base, { true }, { true }, { fail() }) {
                try {
                    delay(2500)
                    richer
                } finally {
                    cancelled = true
                }
            }
            fail("Cancelled navigation resumed")
        }
        advanceTimeBy(100)
        job.cancelAndJoin()
        assertTrue(cancelled)
    }

    @Test fun switchedProfileReceivesNeitherEarlyNorLateData() = runTest {
        var active = true
        launch { delay(100); active = false }
        val result = resolveDetailPresentation(base, { active }, { true }, { fail() }) {
            delay(2500)
            richer
        }
        assertNull(result)
    }

    @Test fun failedOptionalLookupPreservesBase() = runTest {
        assertSame(base, resolveDetailPresentation(base, { true }, { true }, { fail() }) {
            throw java.io.IOException("test")
        })
    }

    @Test fun earlyDisplayRequiresUsableMovieOrSeries() {
        assertTrue(base.canPresentBeforeEnrichment())
        assertTrue(base.copy(type = ContentType.MOVIE, rawType = "movie", videos = emptyList()).canPresentBeforeEnrichment())
        assertFalse(base.copy(type = ContentType.TV).canPresentBeforeEnrichment())
        assertFalse(base.copy(type = ContentType.CHANNEL).canPresentBeforeEnrichment())
        assertFalse(base.copy(name = " ").canPresentBeforeEnrichment())
        assertFalse(base.copy(id = "").canPresentBeforeEnrichment())
        assertFalse(base.copy(videos = emptyList()).canPresentBeforeEnrichment())
        assertFalse(base.copy(videos = listOf(episode(1, 1).copy(id = ""))).canPresentBeforeEnrichment())
    }

    @Test fun lateArtworkKeepsSelectedSeasonAndProgress() {
        val state = MetaDetailsUiState(isLoading = false, meta = base, selectedSeason = 2,
            seasons = listOf(1, 2), episodesForSeason = listOf(episode(2, 1)), isInLibrary = true)
        val updated = richer.copy(videos = listOf(episode(1, 1), episode(2, 1, "poster")))
        assertEquals(state.copy(meta = updated, episodesForSeason = listOf(episode(2, 1, "poster"))),
            state.withDetailArtwork(updated))
        assertSame(state, state.withDetailArtwork(updated.copy(id = "tt456")))
        val pending = state.copy(isLoading = true)
        assertSame(pending, pending.withDetailArtwork(updated))
    }

    @Test fun watchedProjectionIgnoresArtButDetectsNumberingReorderOrIdentityChanges() {
        val videos = base.videos
        assertTrue(sameEpisodeKeys(videos, videos.map { it.copy(seasonPoster = "poster") }))
        assertFalse(sameEpisodeKeys(videos, videos.reversed()))
        assertFalse(sameEpisodeKeys(videos, videos.map { it.copy(id = "other") }))
        assertFalse(sameEpisodeKeys(videos, videos.map { it.copy(episode = 2) }))
        assertFalse(sameEpisodeKeys(null, videos))
    }

    @Test fun postersFavorFirstUsefulEpisodeThenFallbackInRequestedOrder() {
        val meta = base.copy(
            videos = listOf(episode(1, 1, " "), episode(1, 2, "one"), episode(1, 3, "alt"), episode(3, 1, "three")),
            seasonPosters = mapOf(1 to "fallback", 2 to "two", 4 to " ")
        )
        assertEquals(listOf(2 to "two", 1 to "one"), resolveSeasonPosters(meta, listOf(2, 1, 4, 2))?.toList())
        assertNull(resolveSeasonPosters(meta, listOf(4)))
        assertNull(resolveSeasonPosters(meta, emptyList()))
    }

    @Test fun posterLookupReadsEachEpisodeOnceForHundredSeasons() {
        var reads = 0
        val videos = object : AbstractList<Video>() {
            override val size = 2000
            override fun get(index: Int): Video {
                reads++
                return episode(index / 20 + 1, index % 20 + 1)
            }
        }
        assertNull(resolveSeasonPosters(base.copy(videos = videos), (1..100).toList()))
        assertEquals(2000, reads)
    }
}
