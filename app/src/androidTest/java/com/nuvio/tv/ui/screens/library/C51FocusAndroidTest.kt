package com.nuvio.tv.ui.screens.library

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class C51FocusAndroidTest {
    @get:Rule val rule = createComposeRule()

    @Test fun libraryOnlyKeepsComposedPostersAndRestoresFocusAfterScroll() {
        val registry = PosterFocusRegistry()
        rule.setContent {
            LazyVerticalGrid(GridCells.Fixed(4), Modifier.size(320.dp, 240.dp).testTag("grid")) {
                items(5_000, key = { it }) { index ->
                    val key = "movie:$index"
                    Box(Modifier.size(80.dp).testTag(key).focusRequester(registry.requester(key)).focusable())
                }
            }
        }
        for (index in listOf(0, 4999, 1010, 0)) {
            rule.onNodeWithTag("grid").performScrollToIndex(index)
            val key = "movie:$index"
            rule.runOnIdle {
                assertTrue(registry.size in 1..100)
                assertTrue(checkNotNull(registry[key]).requestFocus())
            }
            rule.onNodeWithTag(key).assertIsFocused()
        }
    }
}
