package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.remote.api.IntroDbApi
import com.nuvio.tv.data.remote.api.IntroDbSegment
import com.nuvio.tv.data.remote.api.IntroDbSegmentsResponse
import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.data.repository.readIntroSegments
import com.nuvio.tv.data.repository.toSkipIntervals
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Response

class C32IntroTest {
    private val markers = IntroDbSegmentsResponse(imdbId = "tt1234567", season = 5, episode = 14,
        intro = IntroDbSegment(startMs = 0, endMs = 45000),
        outro = IntroDbSegment(startSec = 2310.0, endSec = 2350.0),
        postCredits = IntroDbSegment(startSec = 2350.0, endSec = 2390.0))

    private class Service(val answer: suspend () -> Response<IntroDbSegmentsResponse>) : IntroDbApi {
        var requests = 0
        override suspend fun getSegments(imdbId: String, season: Int?, episode: Int?, isMovie: Boolean?): Response<IntroDbSegmentsResponse> {
            requests++
            assertEquals("tt1234567", imdbId)
            assertEquals(5, season)
            assertEquals(14, episode)
            assertNull(isMovie)
            return answer()
        }
    }
    private suspend fun read(api: IntroDbApi) = readIntroSegments(api, "tt1234567", 5, 14, false)

    @Test fun lateIntroBoundaryResumeAndChapters() = runTest {
        val api = Service { delay(1800); Response.success(markers) }
        val intervals = requireNotNull(read(api))
        assertEquals(1, api.requests)
        assertEquals("intro", findActiveSkipInterval(intervals, 0)?.type)
        assertEquals("intro", findActiveSkipInterval(intervals, 1800)?.type)
        assertEquals(45.0, findActiveSkipInterval(intervals, 44_999)!!.endTime, 0.0)
        assertNull(findActiveSkipInterval(intervals, 45_000))
        assertNull(findActiveSkipInterval(intervals, 88_000))
        val chapter = SkipInterval(10.0, 42.0, "intro", "chapter")
        val merged = mergeSkipIntervals(intervals, listOf(chapter))
        assertNull(findActiveSkipInterval(merged, 0))
        assertEquals(chapter, findActiveSkipInterval(merged, 10_000))
        assertNull(findActiveSkipInterval(merged, 42_000))
        val ending = requireNotNull(findActiveSkipInterval(merged, 2_323_000))
        assertEquals("introdb", ending.followingPostCreditsScene(merged, 2_400_000)?.provider)
        assertNull(findActiveSkipInterval(merged, 2_375_000))
    }

    @Test fun failureIsNotAConfirmedMiss() = runTest {
        fun status(code: Int) = Service { Response.error(code, "".toResponseBody()) }
        assertTrue(requireNotNull(read(status(404))).isEmpty())
        assertTrue(requireNotNull(read(Service { Response.success(IntroDbSegmentsResponse()) })).isEmpty())
        for (code in listOf(401, 403, 429, 500, 503)) assertNull(read(status(code)))
        assertNull(read(Service { throw java.io.IOException() }))
        val late = Service { delay(8001); Response.success(markers) }
        assertNull(read(late))
        assertEquals(1, late.requests)
        for (stale in listOf(markers.copy(imdbId = "tt7654321"), markers.copy(season = 4),
            markers.copy(episode = 15), markers.copy(isMovie = true))) {
            assertNull(read(Service { Response.success(stale) }))
        }
    }

    @Test fun cancelledLookupCannotDeliverAfterNewEpisode() = runTest {
        val gate = CompletableDeferred<Unit>()
        var delivered = false
        val old = launch(start = CoroutineStart.UNDISPATCHED) {
            read(Service { gate.await(); Response.success(markers) })
            delivered = true
        }
        old.cancelAndJoin()
        gate.complete(Unit)
        assertFalse(delivered)
        assertEquals(3, read(Service { Response.success(markers) })!!.size)
    }

    @Test fun realRetrofitContractAgainstLocalFixture() = runBlocking {
        okhttp3.mockwebserver.MockWebServer().use { server ->
            // Public reference episode with a 6–105 s intro, no online dependency.
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(
                """{"imdb_id":"tt0944947","season":1,"episode":2,"is_movie":false,"intro":{"start_sec":6,"end_sec":105}}"""
            ))
            val api = retrofit2.Retrofit.Builder().baseUrl(server.url("/"))
                .addConverterFactory(retrofit2.converter.moshi.MoshiConverterFactory.create())
                .build().create(IntroDbApi::class.java)
            val segments = requireNotNull(readIntroSegments(api, "tt0944947", 1, 2, false))
            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/segments?imdb_id=tt0944947&season=1&episode=2", request.path)
            assertNull(findActiveSkipInterval(segments, 5999L))
            assertEquals("intro", findActiveSkipInterval(segments, 6000L)?.type)
            assertNull(findActiveSkipInterval(segments, 105000L))
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun recapAndMovieUseTheirOwnRules() {
        val response = markers.copy(recap = IntroDbSegment(0.0, 18.5), intro = IntroDbSegment(18.5, 45.0))
        assertEquals("recap", findActiveSkipInterval(response.toSkipIntervals(false), 18499)?.type)
        assertEquals("intro", findActiveSkipInterval(response.toSkipIntervals(false), 18500)?.type)
        val movie = response.copy(outro = IntroDbSegment(2310.0, 2400.0)).toSkipIntervals(true)
        assertEquals("movie-credits", movie.first().type)
        assertEquals(2350.0, movie.first().endTime, 0.0)
        assertNull(findActiveSkipInterval(movie, 0))
        assertTrue(response.copy(intro = IntroDbSegment(-1.0, 1.0), recap = IntroDbSegment(2.0, 1.0))
            .toSkipIntervals(false).none { it.type == "intro" || it.type == "recap" })
    }
}
