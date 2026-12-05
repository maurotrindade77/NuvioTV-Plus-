package com.nuvio.tv.ui.screens.settings

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.R
import com.nuvio.tv.data.local.DeviceLocalPlayerPreferences
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.ui.theme.NuvioTheme
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackHttpSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun dpadCanCancelAllowConfirmationApplyAndRevert() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val temp = File(target.cacheDir, "http-policy-${UUID.randomUUID()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = temp
        }
        val viewModel = PlaybackHttpSettingsViewModel(DeviceLocalPlayerPreferences(context))
        try {
            compose.setContent { NuvioTheme { PlaybackHttpSettings(viewModel) } }
            val title = target.getString(R.string.media_http_policy_title)
            val cancel = target.getString(R.string.media_http_cancel)
            val row = compose.onNodeWithText(title)
            compose.waitUntil(5_000) { viewModel.state.value.policy?.mode == PlaybackHttpMode.ASK }
            row.performSemanticsAction(SemanticsActions.RequestFocus)

            press(Key.DirectionCenter)
            press(Key.DirectionDown)
            press(Key.DirectionCenter)
            compose.onNodeWithText(cancel).assertIsFocused()
            press(Key.DirectionCenter)
            assertEquals(PlaybackHttpMode.ASK, viewModel.state.value.policy?.mode)
            row.assertIsFocused()

            press(Key.DirectionCenter)
            press(Key.DirectionDown)
            press(Key.DirectionCenter)
            press(Key.DirectionRight)
            press(Key.DirectionCenter)
            compose.waitUntil(5_000) { viewModel.state.value.policy?.mode == PlaybackHttpMode.ALLOW }
            row.assertIsFocused()

            press(Key.DirectionCenter)
            press(Key.DirectionUp)
            press(Key.DirectionUp)
            press(Key.DirectionCenter)
            compose.waitUntil(5_000) { viewModel.state.value.policy?.mode == PlaybackHttpMode.BLOCK }
            row.assertIsFocused()
        } finally {
            temp.deleteRecursively()
        }
    }

    private fun press(key: Key) {
        compose.onNode(isFocused()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }
}
