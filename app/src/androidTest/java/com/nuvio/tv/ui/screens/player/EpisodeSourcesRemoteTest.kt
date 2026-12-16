package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.ui.screens.stream.exerciseC21
import com.nuvio.tv.ui.screens.stream.SourceSurface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EpisodeSourcesRemoteTest {
    @Test fun c21Remote() = compose.exerciseC21(SourceSurface.EPISODE)
    @get:Rule val compose = createComposeRule()

    @Test fun projectsProgressiveEpisodeSourcesAndKeepsFiltersLocal() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val first = source("Dub A 1080p", "Dublado")
        val second = source("Dub B 720p", "Dublado")
        val original = source("Original 1080p", "Audio: English")
        val unknown = source("Unknown metadata", "")
        val other = source("Other addon 1080p", "Dublado", "Other")
        val late = source("Late dub 1080p", "Dublado")
        var state by mutableStateOf(PlayerUiState(
            showEpisodeStreams = true,
            episodeStreamsForVideoId = "ep-2",
            episodeStreamsSeason = 1,
            episodeStreamsEpisode = 2,
            episodeAllStreams = listOf(first, second, original, unknown, other),
            episodeAvailableAddons = listOf("Fixture", "Other"),
            episodeSelectedAddonFilter = "Fixture",
        ))
        var selected: Stream? = null
        var reloads = 0
        var backs = 0
        compose.setContent {
            NuvioTheme {
                EpisodesSidePanel(
                    uiState = state,
                    episodesFocusRequester = remember { FocusRequester() },
                    streamsFocusRequester = remember { FocusRequester() },
                    onClose = {},
                    onBackToEpisodes = { backs++ },
                    onReloadEpisodeStreams = { reloads++ },
                    onSeasonSelected = {},
                    onAddonFilterSelected = { state = state.copy(episodeSelectedAddonFilter = it) },
                    onEpisodeSelected = {},
                    onEpisodeManualPlay = {},
                    onStreamSelected = { selected = it },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        fun counted(label: String, count: Int) =
            context.getString(R.string.stream_filter_option_count, label, count)
        val dubbed = context.getString(R.string.stream_filter_dubbed)
        val allQualities = context.getString(R.string.stream_filter_all_qualities)
        val allLanguages = context.getString(R.string.stream_filter_all_languages)
        val back = context.getString(R.string.episodes_panel_back)

        compose.onNodeWithText(first.name.orEmpty()).assertIsFocused()
        press(Key.DirectionUp)
        compose.onAllNodes(androidx.compose.ui.test.hasText(counted(allQualities, 4)) and isFocused()).fetchSemanticsNodes()
            .also { assertEquals(1, it.size) }
        press(Key.DirectionUp)
        compose.onAllNodes(androidx.compose.ui.test.hasText(counted(allLanguages, 4)) and isFocused()).fetchSemanticsNodes()
            .also { assertEquals(1, it.size) }
        repeat(2) { press(Key.DirectionUp) }
        compose.onNodeWithText(back).assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(1, backs)

        choose(counted(dubbed, 2))
        press(Key.DirectionDown)
        press(Key.DirectionRight)
        compose.onNodeWithText(counted("1080p", 1)).assertIsFocused()
        press(Key.DirectionCenter)
        compose.onNodeWithText(counted("1080p", 1)).assertIsFocused().assertIsSelected()
        compose.onNodeWithText(first.name.orEmpty()).assertExists()
        compose.onNodeWithText(second.name.orEmpty()).assertDoesNotExist()
        compose.onNodeWithText(other.name.orEmpty()).assertDoesNotExist()
        compose.onRoot().captureC12Sources("episode")

        compose.onNodeWithText(first.name.orEmpty()).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.runOnIdle { state = state.copy(episodeAllStreams = listOf(late) + state.episodeAllStreams) }
        compose.onNodeWithText(first.name.orEmpty()).assertIsFocused()
        compose.onNodeWithText(counted("1080p", 2)).assertIsSelected()
        compose.runOnIdle { state = state.copy(episodeAllStreams = listOf(second, original, unknown, other)) }
        compose.onNodeWithText(context.getString(R.string.stream_filter_empty)).assertExists()
        compose.onNodeWithText(counted(dubbed, 0)).assertIsSelected()
        choose(context.getString(R.string.stream_filter_clear))
        assertEquals("Fixture", state.episodeSelectedAddonFilter)
        compose.onNodeWithText(other.name.orEmpty()).assertDoesNotExist()
        compose.onNodeWithText(second.name.orEmpty()).assertExists()

        choose(counted(dubbed, 1))
        compose.runOnIdle { state = state.copy(episodeStreamsForVideoId = "ep-3", episodeStreamsEpisode = 3) }
        compose.onNodeWithText(original.name.orEmpty()).assertExists()
        choose(second.name.orEmpty())
        assertEquals(second, selected)
        assertEquals(0, reloads)
    }

    private fun choose(label: String) {
        compose.onNodeWithText(label).performSemanticsAction(SemanticsActions.RequestFocus)
        press(Key.DirectionCenter)
    }

    private fun press(key: Key) {
        compose.onNode(isFocused()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun source(name: String, description: String, addon: String = "Fixture") = Stream(
        name, null, description, "https://fixture.invalid/${name.replace(' ', '-')}",
        null, null, null, null, null, addon, null,
    )
}
