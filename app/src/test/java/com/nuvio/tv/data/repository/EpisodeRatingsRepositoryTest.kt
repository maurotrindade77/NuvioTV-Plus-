package com.nuvio.tv.data.repository

import com.nuvio.tv.BuildConfig
import com.nuvio.tv.data.remote.api.ImdbTapframeApi
import com.nuvio.tv.data.remote.api.SeriesGraphApi
import com.squareup.moshi.Moshi
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

class EpisodeRatingsRepositoryTest {
    @Test(timeout = 12_000)
    fun configuredFallbackIsAlignedCoalescedAndCachedWhileMissingConfigurationMakesNoCalls() = runBlocking {
        MockWebServer().use { server ->
            val primaryEnabled = BuildConfig.IMDB_TAPFRAME_API_BASE_URL.isNotBlank()
            val fallbackEnabled = BuildConfig.IMDB_RATINGS_API_BASE_URL.isNotBlank()
            if (primaryEnabled) server.enqueue(MockResponse().setResponseCode(403).setBody("Unavailable").setBodyDelay(150, MILLISECONDS))
            if (fallbackEnabled) server.enqueue(MockResponse().setBody(RATINGS).setBodyDelay(150, MILLISECONDS))
            val repository = buildRepository(server)
            val episodes = listOf(AddonEpisodeAirDate(1, 6, "2022-09-02"), AddonEpisodeAirDate(3, 1, "2024-08-29"))
            val expected = if (fallbackEnabled) mapOf((1 to 6) to 7.3, (3 to 1) to 8.1) else emptyMap()
            val results = List(4) { async { repository.getEpisodeRatings("tt7631058", 84773, episodes) } }.awaitAll()
            assertEquals(List(4) { expected }, results)
            if (fallbackEnabled || !primaryEnabled) {
                assertEquals(expected, repository.getEpisodeRatings("tt7631058", 84773, episodes))
            }
            assertEquals(listOf(primaryEnabled, fallbackEnabled).count { it }, server.requestCount)
            if (primaryEnabled) assertEquals("/api/shows/tt7631058/season-ratings", server.takeRequest().path)
            if (fallbackEnabled) assertEquals("/api/shows/84773/season-ratings", server.takeRequest().path)
        }
    }

    @Test(timeout = 12_000)
    fun transientProviderFailureIsRetriedAndValidPrimaryDoesNotQueryFallback() = runBlocking {
        if (BuildConfig.IMDB_TAPFRAME_API_BASE_URL.isBlank()) return@runBlocking
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setBody(RATINGS))
            val repository = buildRepository(server)
            val episodes = listOf(AddonEpisodeAirDate(1, 6, "2022-09-02"), AddonEpisodeAirDate(3, 1, "2024-08-29"))
            assertEquals(emptyMap<Pair<Int, Int>, Double>(), repository.getEpisodeRatings("tt7631058", null, episodes))
            assertEquals(mapOf((1 to 6) to 7.3, (3 to 1) to 8.1), repository.getEpisodeRatings("tt7631058", null, episodes))
            assertEquals(2, server.requestCount)
        }
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(RATINGS))
            val repository = buildRepository(server)
            val episodes = listOf(AddonEpisodeAirDate(1, 1, "2022-09-02"))
            assertEquals(mapOf((1 to 1) to 7.3), repository.getEpisodeRatings("tt7631058", 84773, episodes))
            assertEquals(1, server.requestCount)
        }
    }

    private fun buildRepository(server: MockWebServer): ImdbEpisodeRatingsRepository {
        val retrofit = Retrofit.Builder().baseUrl(server.url("/"))
            .addConverterFactory(MoshiConverterFactory.create(Moshi.Builder().build())).build()
        return ImdbEpisodeRatingsRepository(retrofit.create(ImdbTapframeApi::class.java), retrofit.create(SeriesGraphApi::class.java))
    }

    private companion object {
        const val RATINGS = """[{"episodes":[{"season_number":1,"episode_number":1,"air_date":"2022-09-02","vote_average":7.3}]},
            {"episodes":[{"season_number":2,"episode_number":1,"air_date":"2024-08-29","vote_average":8.1}]}]"""
    }
}
