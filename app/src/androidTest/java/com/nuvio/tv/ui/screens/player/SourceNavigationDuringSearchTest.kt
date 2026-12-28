package com.nuvio.tv.ui.screens.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nuvio.tv.core.network.OriginProgress
import com.nuvio.tv.core.network.OriginStatus
import com.nuvio.tv.ui.components.SourceChipItem
import com.nuvio.tv.ui.components.SourceChipStatus
import com.nuvio.tv.ui.screens.stream.ManualSourceBrowser
import com.nuvio.tv.ui.screens.stream.SourceSurface
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SourceNavigationDuringSearchTest {
    @get:Rule val compose = createComposeRule()

    @Test fun initial() = exercise(SourceSurface.INITIAL)
    @Test fun inPlayer() = exercise(SourceSurface.CURRENT)
    @Test fun nextEpisode() = exercise(SourceSurface.EPISODE)

    @Test fun burstOfDirectionsUsesTheLastRequestedRowAndSkipsUnavailableOnes() = with(compose) {
        val sources = sourcesC32("A", 120).toMutableList()
        sources[2] = sources[2].copy(url = null)
        var chosen = -1
        setContent {
            NuvioTheme {
                ManualSourceBrowser(SourceSurface.CURRENT, 1, sources, 1, emptyList(), null,
                    false, null, null, {}, {}, {}, { _, index -> chosen = index })
            }
        }
        onNodeWithTag("manual-card-0").assertIsFocused().performKeyInput {
            repeat(8) { pressKey(Key.DirectionDown) }
            repeat(2) { pressKey(Key.DirectionUp) }
        }
        onNodeWithTag("manual-card-7").assertIsFocused().assertIsDisplayed()
            .performKeyInput { pressKey(Key.DirectionCenter) }
        runOnIdle { assertEquals(7, chosen) }
    }

    @Test fun liveTabsSkipPendingAndFailedProvidersWithoutReloading() = with(compose) {
        var selected by mutableStateOf<String?>("A")
        val changes = mutableListOf<String?>()
        setContent {
            NuvioTheme {
                AddonFilterChips(
                    addons = listOf("A", "B", "C", "D"),
                    sourceChips = listOf(
                        SourceChipItem("B", SourceChipStatus.LOADING),
                        SourceChipItem("C", SourceChipStatus.ERROR)
                    ),
                    selectedAddon = selected,
                    onRefresh = { fail("Unexpected reload") },
                    onAddonSelected = { selected = it; changes += it }
                )
            }
        }
        onNodeWithText("A").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            .performKeyInput { pressKey(Key.DirectionRight) }
        onNodeWithText("D").assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
        onNodeWithText("A").assertIsFocused()
        runOnIdle { assertEquals(listOf("D", "A"), changes) }
    }

    private fun exercise(surface: SourceSurface) = with(compose) {
        val first = sourcesC32("C", 6)
        val late = sourcesC32("A", 140)
        val progress = MutableStateFlow(listOf(
            OriginProgress("A", "Shared", OriginStatus.SEARCHING),
            OriginProgress("C", "Shared", OriginStatus.READY)
        ))
        var input by mutableStateOf(first)
        var chosen = -1
        setContent {
            NuvioTheme {
                Box(Modifier.width(520.dp).fillMaxHeight()) {
                    ManualSourceBrowser(surface, 1, input, 1, emptyList(), progress, false, null, null,
                        {}, {}, {}, { stream, index ->
                            assertSame(input[index], stream)
                            chosen = index
                        })
                }
            }
        }
        fun row(i: Int) = onNodeWithTag("manual-card-$i")
        fun press(key: Key) = onNode(isFocused()).performKeyInput { pressKey(key) }
        row(0).assertIsFocused()
        press(Key.DirectionDown)
        row(1).assertIsFocused()
        runOnIdle {
            input = late + first
            progress.value = progress.value.map { it.copy(status = OriginStatus.READY) }
        }
        row(141).assertIsDisplayed().assertIsFocused()
        press(Key.DirectionUp)
        row(140).assertIsFocused()
        // A second Up must reach the toolbar, not an item from the late batch.
        press(Key.DirectionUp)
        onNodeWithTag("manual-more").assertIsFocused()
        press(Key.DirectionDown)
        row(140).assertIsFocused()
        press(Key.DirectionCenter)
        runOnIdle { assertEquals(140, chosen) }
    }
}
