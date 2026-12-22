package com.nuvio.tv.ui.screens.stream

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.R
import com.nuvio.tv.core.network.OriginProgress
import com.nuvio.tv.core.network.OriginStatus
import com.nuvio.tv.core.streams.StreamBadgePlacement
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBadge
import com.nuvio.tv.domain.model.StreamBehaviorHints
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class C23SourceCardTest {
    @get:Rule val compose = createComposeRule()

    @Test fun initial() = exercise(SourceSurface.INITIAL)
    @Test fun current() = exercise(SourceSurface.CURRENT)
    @Test fun episode() = exercise(SourceSurface.EPISODE)

    private fun exercise(surface: SourceSurface) = with(compose) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val filename = "A long movie name ".repeat(10) + "2026.mkv"
        val b = Stream("720p", null, "Audio eng", "https://example.invalid/b",
            null, null, null, null, StreamBehaviorHints(null, null, null, null,
                videoSize = 1073741824L, filename = filename), "Shared", null,
            addonSourceKey = "b", responseIndex = 0)
        val a1 = b.copy(addonSourceKey = "a", url = "https://example.invalid/a", behaviorHints = null)
        val a2 = a1.copy(name = "4K", description = "Audio pt-BR", responseIndex = 1,
            url = "https://example.invalid/a2")
        val origins = MutableStateFlow(listOf("a", "b").map { OriginProgress(it, "Shared", OriginStatus.READY) })
        // Keep enough rows below B for its original offset to remain reachable after insertion.
        val tail = (1..4).map { index ->
            b.copy(responseIndex = index, behaviorHints = null, url = "https://example.invalid/b$index")
        }
        var input by mutableStateOf(listOf(b) + tail)
        var top by mutableStateOf(true)
        var size by mutableStateOf(true)
        var selected: Pair<Stream, Int>? = null
        var restored by mutableStateOf(false)
        setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.2f)) {
                    Box(Modifier.width(520.dp).fillMaxHeight()) {
                        ManualSourceBrowser(surface, 23, input, 1, emptyList(), origins, false, null, null,
                            {}, {}, {}, { stream, index -> selected = stream to index },
                            active = if (surface == SourceSurface.CURRENT) 0 else -1,
                            restore = if (surface == SourceSurface.INITIAL && !restored) 0 else null,
                            restored = { restored = true }, showAddonLogo = true, showFileSizeBadges = size,
                            badgePlacement = if (top) StreamBadgePlacement.TOP else StreamBadgePlacement.BOTTOM)
                    }
                }
            }
        }
        fun card(index: Int) = onNodeWithTag("manual-card-$index")
        fun text(value: String) = onNodeWithText(value, useUnmergedTree = true)
        card(0).assertIsFocused()
        text(filename).assertExists()
        val label = context.getString(R.string.streams_size, context.getString(R.string.unit_size_gb, "1.0"))
        text(label).assertExists()
        // Establish a real navigation anchor before testing offset preservation.
        card(0).performKeyInput { pressKey(Key.DirectionDown) }
        card(1).assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        card(0).assertIsFocused()
        val before = card(0).fetchSemanticsNode().boundsInRoot.top
        val badged = b.copy(badges = listOf(StreamBadge("C23", tagStyle = StreamBadge.STYLE_LABEL)))
        runOnIdle { input = listOf(badged, a2, a1) + tail }
        card(0).assertIsFocused()
        assertEquals(before, card(0).fetchSemanticsNode().boundsInRoot.top, 2f)
        fun y(value: String) = text(value).fetchSemanticsNode().boundsInRoot.top
        assertTrue(y("C23") < y(filename))
        runOnIdle { top = false; size = false }
        text(label).assertDoesNotExist()
        assertTrue(y("C23") > y(filename))
        card(0).performKeyInput { pressKey(Key.DirectionUp) }
        card(1).assertIsFocused()
        card(1).performKeyInput { pressKey(Key.DirectionUp) }
        card(2).assertIsFocused()
        runOnIdle { assertNull(selected) }
        card(2).performKeyInput { pressKey(Key.DirectionCenter) }
        runOnIdle {
            assertEquals(a1 to 2, selected)
            assertEquals(surface == SourceSurface.INITIAL, restored)
        }
    }
}
