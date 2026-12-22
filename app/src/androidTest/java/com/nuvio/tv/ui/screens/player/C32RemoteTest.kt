package com.nuvio.tv.ui.screens.player

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.R
import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.ui.screens.stream.*
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class C32RemoteTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val next = NextEpisodeInfo("real-next", 5, 15, "Fixture", null, null, null, true, unairedMessage = null)
    private fun key(key: Key) {
        compose.onNode(isFocused()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test fun initial() = progressive(SourceSurface.INITIAL)
    @Test fun current() = progressive(SourceSurface.CURRENT)
    @Test fun episode() = progressive(SourceSurface.EPISODE)

    private fun progressive(surface: SourceSurface) = with(compose) {
        val c = sourcesC32("C", 57, "Slow")
        val b = sourcesC32("B", 58).reversed()
        val a = sourcesC32("A", 11).reversed()
        val full = c + b + a
        var input by mutableStateOf(c)
        var generation by mutableLongStateOf(1L)
        var selected = 0
        var reloads = 0
        setContent {
            NuvioTheme {
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.CenterEnd) {
                    Box(Modifier.width(520.dp).fillMaxHeight().background(NuvioTheme.colors.BackgroundElevated)
                        .padding(16.dp)) {
                        ManualSourceBrowser(surface, 32, input, generation, emptyList(), null, false, null, null,
                            {}, {}, { reloads++ }, { stream, index ->
                                assertSame(stream, input[index])
                                assertEquals(a.last(), stream)
                                selected++
                            }, active = if (surface == SourceSurface.CURRENT) 0 else -1,
                            installationOrder = listOf("A", "B", "C"))
                    }
                }
            }
        }
        fun card(i: Int) = onNodeWithTag("manual-card-$i")
        card(0).assertIsFocused()
        val top = card(0).fetchSemanticsNode().boundsInRoot.top
        runOnIdle { input = c + b }
        card(114).assertIsFocused()
        runOnIdle { input = full }
        card(125).assertIsFocused().assertIsDisplayed()
        assertEquals(top, card(125).fetchSemanticsNode().boundsInRoot.top, 2f)
        screenshotC32(surface.name)
        key(Key.DirectionDown)
        card(124).assertIsFocused()
        card(124).performKeyInput { keyDown(Key.DirectionCenter) }
        runOnIdle { input = full.filterIndexed { index, _ -> index != 124 }; generation++ }
        onNode(isFocused()).performKeyInput { keyUp(Key.DirectionCenter) }
        runOnIdle { assertEquals(0, selected) }
        val reload = onNodeWithTag("manual-reload")
        reload.performSemanticsAction(SemanticsActions.RequestFocus)
        key(Key.DirectionCenter)
        runOnIdle { input = full; generation++ }
        reload.assertIsFocused()
        key(Key.DirectionDown)
        card(125).assertIsFocused()
        key(Key.DirectionCenter)
        runOnIdle {
            assertEquals(1, selected)
            assertEquals(1, reloads)
        }
    }

    @Test fun introThenCountdownAndEndPromptToManualEpisode() {
        val markers = listOf(SkipInterval(0.0, 45.0, "intro", "introdb"))
        var pos by mutableLongStateOf(1_500L)
        var skips = 0
        var selected = 0
        var state by mutableStateOf(PlayerUiState(contentType = "series", currentVideoId = "playing",
            currentSeason = 5, currentEpisode = 14, nextEpisode = next, streamAutoPlayNextEpisodeEnabled = true))
        val destination = sourcesC32("Target", 1)
        fun open(id: String) {
            assertEquals(next.videoId, id)
            state = state.holdForManualNext(id).copy(episodeStreamsForVideoId = id,
                episodeStreamsSeason = next.season, episodeStreamsEpisode = next.episode,
                episodeAllStreams = destination, episodeFilteredStreams = destination)
        }
        fun close() { state = state.copy(showEpisodeStreams = false, showEpisodesPanel = false) }
        compose.mainClock.autoAdvance = false
        compose.setContent {
            androidx.activity.compose.BackHandler(enabled = state.showEpisodesPanel, onBack = ::close)
            NuvioTheme {
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    when {
                        pos < 45000 -> SkipIntroButton(findActiveSkipInterval(markers, pos), false, false,
                            onSkip = { skips++; pos = 45000 }, onDismiss = {})
                        state.showEpisodesPanel -> EpisodesSidePanel(state, remember { FocusRequester() },
                            remember { FocusRequester() }, ::close, ::close, {}, {}, {}, {}, {}, {
                                assertSame(destination.single(), it)
                                assertEquals(next.videoId, state.episodeStreamsForVideoId)
                                selected++
                            })
                        state.confirmNextOnEnd(true) -> NextEpisodeEndPromptOverlay(next, { error("automatic") },
                            { error("exit") }, onChooseSources = ::open)
                        else -> PostPlayOverlay(PostPlayMode.AutoPlay(next, countdownSec = 2), false, false,
                            remember { FocusRequester() }, null, null, { error("automatic") }, {}, {}, onChooseSources = ::open)
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(700)
        compose.onNodeWithText(context.getString(R.string.skip_intro), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(isFocused()).assertExists()
        screenshotC32("intro")
        key(Key.DirectionCenter)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(1, skips) }
        key(Key.DirectionDown)
        screenshotC32("countdown")
        key(Key.DirectionCenter)
        compose.onNodeWithTag("manual-card-0").assertIsFocused()
        compose.runOnIdle { state = state.copy(playbackEnded = true) }
        compose.onNodeWithTag("manual-card-0").assertIsFocused()
        screenshotC32("target")
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals("playing", state.currentVideoId)
            assertEquals(0, selected)
            assertTrue(state.confirmNextOnEnd(true))
        }
        key(Key.DirectionDown)
        screenshotC32("end")
        key(Key.DirectionCenter)
        compose.onNodeWithTag("manual-card-0").assertIsFocused()
        key(Key.DirectionCenter)
        compose.runOnIdle { assertEquals(1, selected) }
    }
}
