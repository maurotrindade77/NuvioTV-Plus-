package com.nuvio.tv.ui.screens.detail

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nuvio.tv.data.remote.api.ImdbTapframeApi
import com.nuvio.tv.data.remote.api.SeriesGraphApi
import com.nuvio.tv.data.repository.AddonEpisodeAirDate
import com.nuvio.tv.data.repository.ImdbEpisodeRatingsRepository
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.ui.theme.NuvioTheme
import com.squareup.moshi.Moshi
import java.util.Locale
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

@RunWith(AndroidJUnit4::class)
class EpisodeRatingsSurfacesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun aRatingReturnedByTheRepositoryAppearsInBothEpisodeSurfaces() {
        val episode = Video("tt7631058:1:6", "Fixture episode", "2022-09-02", null,
            season = 1, episode = 6, overview = null)
        val ratings = MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(403))
            server.enqueue(MockResponse().setBody("""[{"episodes":[
                {"season_number":2,"episode_number":1,"air_date":"2022-09-02","vote_average":7.3}
            ]}]"""))
            val retrofit = Retrofit.Builder().baseUrl(server.url("/"))
                .addConverterFactory(MoshiConverterFactory.create(Moshi.Builder().build())).build()
            val repository = ImdbEpisodeRatingsRepository(retrofit.create(ImdbTapframeApi::class.java), retrofit.create(SeriesGraphApi::class.java))
            runBlocking {
                withTimeout(7_000L) {
                    repository.getEpisodeRatings("tt7631058", 84773, listOf(AddonEpisodeAirDate(1, 6, episode.released)))
                }.also { assertEquals(2, server.requestCount) }
            }
        }
        assertEquals(mapOf((1 to 6) to 7.3), ratings)
        compose.setContent {
            NuvioTheme {
                Column {
                    EpisodesRow(listOf(episode), episodeRatings = ratings, onEpisodeClick = {}, onToggleEpisodeWatched = {})
                    EpisodeRatingsSection(listOf(episode), ratings, isLoading = false, error = null)
                }
            }
        }
        compose.onNodeWithContentDescription("S1E6, ${String.format("%.1f", 7.3)}").assertExists()
        compose.onAllNodesWithText(String.format(Locale.US, "%.1f", 7.3), useUnmergedTree = true)
            .assertCountEquals(if (String.format("%.1f", 7.3) == "7.3") 2 else 1)
    }
}
