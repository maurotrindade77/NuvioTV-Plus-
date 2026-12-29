package com.nuvio.tv.ui.screens.player

import android.graphics.Bitmap
import android.os.Build
import android.os.ParcelFileDescriptor
import com.nuvio.tv.ui.screens.stream.exerciseC21
import com.nuvio.tv.ui.screens.stream.SourceSurface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.stream.ManualStreamFilters
import com.nuvio.tv.ui.screens.stream.ManualStreamSelection
import com.nuvio.tv.ui.theme.NuvioTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StreamSourcesPanelRemoteTest {
    @Test fun c21Remote() = compose.exerciseC21(SourceSurface.CURRENT)
    @get:Rule val compose = createComposeRule()

    @Test fun opensOnPlayingSourceThenFiltersWithoutSelectingOrReloading() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val first = source("Alpha 1080p", "Áudio: Português")
        val playing = source("Beta 720p", "Audio: English")
        var state by mutableStateOf(PlayerUiState(
            sourceAllStreams = listOf(first, playing),
            sourceAvailableAddons = listOf("Fixture"),
            currentStreamUrl = playing.url,
            currentStreamAddonName = playing.addonName,
        ))
        val filters = ManualStreamFilters()
        var externalActions = 0
        compose.setContent {
            NuvioTheme {
                StreamSourcesSidePanel(
                    uiState = filters.projectPlayerSources(state),
                    currentFilename = null,
                    streamsFocusRequester = remember { FocusRequester() },
                    onClose = {},
                    onReload = { externalActions++ },
                    onAddonFilterSelected = { state = state.copy(sourceSelectedAddonFilter = it) },
                    onManualFilterSelected = { state = state.copy(sourceManualSelection = it) },
                    onClearFilters = { state = state.copy(sourceManualSelection = ManualStreamSelection()) },
                    onStreamSelected = { externalActions++ },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        compose.onNodeWithText("Beta 720p").assertIsFocused()
        val firstCard = compose.onNodeWithText("Alpha 1080p")
        val beforeFocus = firstCard.fetchSemanticsNode().boundsInRoot
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionUp) }
        firstCard.assertIsFocused()
        assertEquals(beforeFocus, firstCard.fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithText(context.getString(R.string.sources_playing)).assertExists()
        compose.onRoot().captureC12Sources("current")
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionUp) }
        val allQuality = context.getString(R.string.stream_filter_all_qualities)
        val allChips = compose.onAllNodesWithText(context.getString(R.string.stream_filter_option_count, allQuality, 2))
        val allLanguages = context.getString(R.string.stream_filter_all_languages)
        // "All" is shared in English. Portuguese distinguishes "Todos" and "Todas".
        if (allLanguages == allQuality) {
            allChips.assertCountEquals(2)
            allChips[1].assertIsFocused()
        } else {
            compose.onNodeWithText(context.getString(R.string.stream_filter_option_count, allLanguages, 2)).assertExists()
            allChips.assertCountEquals(1)
            allChips[0].assertIsFocused()
        }
        val locale = context.resources.configuration.locales[0]
        val portuguese = Locale.forLanguageTag("pt").getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
        compose.onNodeWithText(context.getString(R.string.stream_filter_option_count, portuguese, 1))
            .performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("Beta 720p").assertDoesNotExist()
        compose.runOnIdle { state = state.copy(sourceAllStreams = listOf(playing)) }
        compose.onNodeWithText(context.getString(R.string.stream_filter_clear)).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("Beta 720p").assertExists()
        val languageChip = compose.onAllNodesWithText(context.getString(R.string.stream_filter_option_count, allLanguages, 1))[0]
        languageChip.performSemanticsAction(SemanticsActions.RequestFocus)
        languageChip.assertIsFocused()
        compose.runOnIdle {
            state = state.copy(sourceAllStreams = listOf(source("Gamma 4K", ""), playing.copy(description = "")))
        }
        compose.onNodeWithText(context.resources.getQuantityString(R.plurals.stream_filter_languages_unspecified, 2, 2))
            .assertExists()
        compose.onNodeWithText(context.getString(R.string.stream_filter_option_count, allQuality, 2)).assertIsFocused()
        compose.onNodeWithText(context.getString(R.string.stream_filter_option_count, "4K", 1)).assertExists()
        compose.runOnIdle { assertEquals(0, externalActions) }
    }

    @Test fun liveReturnUsesThePreviousSourceOnExplicitConfirmationOnly() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val first = source("A", "")
        val second = source("B", "")
        val from = PlayerUiState(contentType = "channel", isLive = true, currentVideoId = "live",
            currentStreamUrl = first.url, currentStreamAddonName = first.addonName,
            sourceAllStreams = listOf(first, second), sourceAvailableAddons = listOf("Fixture"))
        val to = from.copy(currentStreamUrl = second.url, liveSourceReturn = LiveSourceReturn(from))
        val clicked = mutableListOf<Stream>()
        val filters = ManualStreamFilters()
        compose.setContent {
            NuvioTheme {
                StreamSourcesSidePanel(
                    uiState = filters.projectPlayerSources(to),
                    currentFilename = null, streamsFocusRequester = remember { FocusRequester() },
                    onClose = {}, onReload = {}, onAddonFilterSelected = {}, onManualFilterSelected = {},
                    onClearFilters = {}, onStreamSelected = { clicked.add(it) }, modifier = Modifier.fillMaxSize()
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText(context.getString(R.string.sources_close))
            .performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithText(context.getString(R.string.live_return_source)).assertIsFocused()
        compose.runOnIdle { assertEquals(0, clicked.size) }
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(listOf(first), clicked) }
    }

    @Test fun liveChangeDefaultsToStayingAndNeedsAnExplicitSwitch() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val first = source("First 720p", "")
        val other = source("Second 1080p", "")
        val state = PlayerUiState(contentType = "channel", isLive = true, isPlaying = true,
            isBuffering = false, showSourcesPanel = true, currentVideoId = "live",
            currentStreamUrl = first.url, currentStreamAddonName = first.addonName,
            sourceAllStreams = listOf(first, other), sourceAvailableAddons = listOf("Fixture"))
        val filters = ManualStreamFilters()
        val selected = mutableListOf<Stream>()
        var closed = 0
        compose.setContent {
            NuvioTheme {
                StreamSourcesSidePanel(uiState = filters.projectPlayerSources(state), currentFilename = null,
                    streamsFocusRequester = remember { FocusRequester() },
                    onClose = { closed++ }, onReload = {}, onAddonFilterSelected = {},
                    onManualFilterSelected = {}, onClearFilters = {}, onStreamSelected = { selected.add(it) },
                    modifier = Modifier.fillMaxSize())
            }
        }
        val label = context.getString(R.string.live_change_stay)
        fun openFromRemote() {
            compose.onNodeWithText("Second 1080p")
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            // The TV dialog is hosted in a separate Android window. Never assign focus to its buttons here.
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(label).fetchSemanticsNodes().size == 1
            }
            compose.runOnIdle { assertTrue(selected.isEmpty()) }
        }
        openFromRemote()
        val stay = compose.onNodeWithText(label)
        stay.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(1,closed); assertTrue(selected.isEmpty()) }
        openFromRemote()
        stay.assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText(context.getString(R.string.live_change_accept))
            .assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(listOf(other),selected) }
    }

    @Test fun explicitCheckStartsOnlyOnceAndExpiredEvidenceStaysOnSource() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val first = source("First 720p", "")
        val other = source("Second 1080p", "")
        val state = PlayerUiState(contentType = "channel", isLive = true, isPlaying = true,
            isBuffering = false, showSourcesPanel = true, currentVideoId = "live",
            currentStreamUrl = first.url, currentStreamAddonName = first.addonName,
            sourceAllStreams = listOf(first,other), sourceAvailableAddons = listOf("Fixture"))
        val returning = state.copy(liveSourceReturn = LiveSourceReturn(state.copy(currentStreamUrl = other.url,
            currentStreamAddonName = other.addonName)))
        val filters = ManualStreamFilters()
        var reviews = 0
        var selected = 0
        compose.setContent {
            NuvioTheme {
                StreamSourcesSidePanel(uiState = filters.projectPlayerSources(returning), currentFilename = null,
                    streamsFocusRequester = remember { FocusRequester() },
                    onClose = {}, onReload = {}, onAddonFilterSelected = {},
                    onManualFilterSelected = {}, onClearFilters = {}, onStreamSelected = { selected++ },
                    onCheckedSwitch = { selected++; true },
                    review = { _, update ->
                        update(HlsSceneAudit.Status.CHECKING)
                        reviews++
                        update(if (reviews == 1) HlsSceneAudit.Status.EXPIRED else HlsSceneAudit.Status.AMBIGUOUS)
                    }, modifier = Modifier.fillMaxSize())
            }
        }
        compose.onNodeWithText("Second 1080p").performSemanticsAction(SemanticsActions.RequestFocus)
            .assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        fun waitFor(id: Int) = compose.waitUntil(5_000) {
            compose.onAllNodesWithText(context.getString(id)).fetchSemanticsNodes().size == 1
        }
        waitFor(R.string.live_change_warning)
        compose.runOnIdle { assertEquals(0, reviews) }
        val stay = compose.onNodeWithText(context.getString(R.string.live_change_stay))
        stay.assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText(context.getString(R.string.live_change_accept)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.live_checked_switch))
            .assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        waitFor(R.string.live_checked_kept)
        waitFor(R.string.live_change_accept)
        stay.assertIsFocused()
        compose.runOnIdle {
            assertEquals(1,reviews)
            assertEquals(0,selected)
        }
    }

    private fun source(name: String, description: String) = Stream(
        name, null, description, "https://fixture.invalid/${name.replace(' ', '-')}",
        null, null, null, null, null, "Fixture", null,
    )
}

/** Keep screenshots in the emulator's scratch directory after Gradle uninstalls the app. */
internal fun SemanticsNodeInteraction.captureC12Sources(screen: String) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val bitmap = captureToImage().asAndroidBitmap()
    val uiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation
    val (stdout, stdin) = uiAutomation.executeShellCommandRw(
        "dd of=/data/local/tmp/c12-sources-$screen.png bs=65536"
    )
    ParcelFileDescriptor.AutoCloseInputStream(stdout).use { output ->
        ParcelFileDescriptor.AutoCloseOutputStream(stdin).use { input ->
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, input))
        }
        output.readBytes()
    }
}
