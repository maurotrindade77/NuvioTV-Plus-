package com.nuvio.tv.ui.screens.player

import androidx.compose.runtime.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class C32SkipTimerTest {
    @get:Rule val compose = createComposeRule()
    @Test fun tenSecondsExcludingControls() = with(compose) {
        mainClock.autoAdvance = false
        var controls by mutableStateOf(false)
        var visible = false
        setContent {
            NuvioTheme {
                SkipIntroButton(SkipInterval(0.0, 45.0, "intro", "introdb"), false, controls,
                    onSkip = {}, onDismiss = {}, onVisibilityChanged = { visible = it })
            }
        }
        mainClock.advanceTimeBy(4_000)
        runOnIdle { assertTrue(visible); controls = true }
        mainClock.advanceTimeBy(8_000)
        runOnIdle { assertTrue(visible); controls = false }
        mainClock.advanceTimeBy(5_500)
        runOnIdle { assertTrue(visible) }
        mainClock.advanceTimeBy(1_000)
        runOnIdle { assertFalse(visible); controls = true }
        mainClock.advanceTimeBy(500)
        runOnIdle { assertTrue(visible) }
    }
}
