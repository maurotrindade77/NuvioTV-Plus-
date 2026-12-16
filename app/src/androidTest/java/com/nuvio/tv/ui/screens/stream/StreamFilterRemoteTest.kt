package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.ui.screens.stream.exerciseC21
import com.nuvio.tv.ui.screens.stream.SourceSurface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.R
import com.nuvio.tv.core.streams.StreamBadgePlacement
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.player.captureC12Sources
import com.nuvio.tv.ui.theme.NuvioTheme
import java.util.Locale
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StreamFilterRemoteTest {
    @Test fun c21Remote() = compose.exerciseC21(SourceSurface.INITIAL)
    @get:Rule val compose = createComposeRule()

    @Test fun dpadReachesFiltersAndClearsAnEmptyResultAfterAnUpdate() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val portuguese = source("Alpha 1080p", "Áudio: Português")
        val english = source("Beta 720p", "Audio: English")
        var all by mutableStateOf(listOf(portuguese, english))
        var selection by mutableStateOf(ManualStreamSelection())
        val filters = ManualStreamFilters()
        compose.setContent {
            NuvioTheme {
                val result = filters.project(all, null, selection)
                RightStreamSection(isLoading = false, resumeText = null, error = null, streams = result.matching,
                    availableAddons = listOf("Fixture"), sourceChips = emptyList(), selectedAddonFilter = null,
                    manualSelection = selection, languageOptions = result.languages, qualityOptions = result.heights,
                    matchingCount = result.matching.size, onLanguageSelected = { selection = selection.copy(language = it) },
                    onQualitySelected = { selection = selection.copy(height = it) }, onClearFilters = { selection = ManualStreamSelection() },
                    showFileSizeBadges = false, showAddonLogo = false, badgePlacement = StreamBadgePlacement.entries.first(),
                    onAddonFilterSelected = {}, onRefresh = {}, sharedStream = null, partySource = null,
                    onSharedStreamSelected = {}, onStreamSelected = { _, _ -> }, focusedStreamIndex = 0, savedStreamKey = null,
                    shouldRestoreFocusedStream = false, onRestoreFocusedStreamHandled = {}, onRetry = {}, hazeState = null,
                    modifier = Modifier.fillMaxSize())
            }
        }
        compose.waitForIdle()
        press(Key.DirectionUp)
        val allQuality = context.getString(R.string.stream_filter_all_qualities)
        val allChips = compose.onAllNodesWithText(context.getString(R.string.stream_filter_option_count, allQuality, 2))
        allChips.assertCountEquals(2)
        allChips[1].assertIsFocused() // Language precedes Quality and both use the same label.
        val locale = context.resources.configuration.locales[0]
        val label = Locale.forLanguageTag("pt").getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
        compose.onNodeWithText(context.getString(R.string.stream_filter_option_count, label, 1))
            .performSemanticsAction(SemanticsActions.RequestFocus)
        press(Key.DirectionCenter)
        compose.onNodeWithText(context.getString(R.string.stream_filter_option_count, label, 1))
            .assertIsFocused().assertIsSelected()
        compose.onRoot().captureC12Sources("initial")
        compose.runOnIdle { all = listOf(english) }
        compose.onNodeWithText(context.getString(R.string.stream_filter_option_count, label, 0)).assertExists()
        compose.onNodeWithText(context.getString(R.string.stream_filter_clear))
            .performSemanticsAction(SemanticsActions.RequestFocus)
        press(Key.DirectionCenter)
        compose.onAllNodesWithText(context.getString(R.string.stream_filter_option_count, allQuality, 1)).assertCountEquals(2)
    }

    @Test fun progressiveResultsKeepTheTopUntilTheRemoteMovesFocus() {
        val b1 = source("B1", "")
        val b2 = source("B2", "")
        val prefix = listOf(source("A1", ""), source("A2", ""), source("A3", ""))
        var sources by mutableStateOf(listOf(b1, b2))
        compose.setContent {
            NuvioTheme {
                RightStreamSection(
                    isLoading = false, resumeText = null, error = null, streams = sources,
                    availableAddons = listOf("Fixture"), sourceChips = emptyList(), selectedAddonFilter = null,
                    manualSelection = ManualStreamSelection(), languageOptions = emptyList(), qualityOptions = emptyList(),
                    matchingCount = sources.size, onLanguageSelected = {}, onQualitySelected = {}, onClearFilters = {},
                    showFileSizeBadges = false, showAddonLogo = false, badgePlacement = StreamBadgePlacement.BOTTOM,
                    onAddonFilterSelected = {}, onRefresh = {}, sharedStream = null, partySource = null,
                    onSharedStreamSelected = {}, onStreamSelected = { _, _ -> }, focusedStreamIndex = 0,
                    savedStreamKey = null, shouldRestoreFocusedStream = false, onRestoreFocusedStreamHandled = {},
                    onRetry = {}, hazeState = null, modifier = Modifier.fillMaxSize(),
                )
            }
        }
        compose.onNodeWithText("B1").assertIsFocused()
        compose.runOnIdle { sources = prefix + sources }
        compose.onNodeWithText("A1").assertIsFocused()
        repeat(4) { press(Key.DirectionDown) }
        compose.onNodeWithText("B2").assertIsFocused()
        compose.runOnIdle { sources = listOf(source("New first", "")) + sources }
        compose.onNodeWithText("B2").assertIsFocused()
    }

    private fun press(key: Key) {
        compose.onNode(isFocused()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun source(name: String, description: String) = Stream(name = name, title = null, description = description,
        url = "https://fixture.invalid/${name.replace(" ", "-")}", ytId = null, infoHash = null, fileIdx = null, externalUrl = null,
        behaviorHints = null, addonName = "Fixture", addonLogo = null)
}
