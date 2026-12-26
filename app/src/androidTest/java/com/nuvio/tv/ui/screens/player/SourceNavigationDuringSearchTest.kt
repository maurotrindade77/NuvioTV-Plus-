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
