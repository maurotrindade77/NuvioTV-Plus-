package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.R
import com.nuvio.tv.data.local.InternalPlayerEngine
import com.nuvio.tv.data.local.PlayerPreference
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.screens.player.AttemptDns
import com.nuvio.tv.ui.screens.player.AttemptEngine
import com.nuvio.tv.ui.screens.player.recentPlaybackAttempts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackSettingsOrganizationTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun attemptHistoryOpensOnCloseAndNavigatesWithDpad() {
        val profile = 99_073
        recentPlaybackAttempts.open(profile, AttemptEngine.MPV, AttemptDns.UNOBSERVED).close()
        recentPlaybackAttempts.open(profile, AttemptEngine.MEDIA3, AttemptDns.SYSTEM).close()
        composeRule.setContent {
            NuvioTheme { PlaybackAttemptTraceDialog(profile) {} }
        }
        val close = composeRule.onNodeWithText(context.getString(R.string.action_close))
        close.performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.onNode(isFocused()).performKeyInput {
            pressKey(Key.DirectionRight)
            pressKey(Key.DirectionCenter)
        }
        composeRule.onNodeWithText("libmpv", substring = true).assertExists()
    }

    @Test
    fun c17ReadLongTraceToLastPageAndBack() {
        val prefs = context.getSharedPreferences("trace_reading", 0)
        val oldSize = prefs.getInt("size", 1)
        val oldMono = prefs.getBoolean("mono", false)
        val lines = listOf("FIRST17", "1234567890".repeat(170), "LAST17")
        try {
            composeRule.setContent {
                NuvioTheme { TraceReader("C17", "fixture", "TCL", lines, "HELP17", null, {}, {}) }
            }
            fun select(id: Int) {
                composeRule.onNodeWithText(context.getString(id))
                    .performSemanticsAction(SemanticsActions.RequestFocus)
                composeRule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
                composeRule.waitForIdle()
            }
            fun until(marker: String, key: Int) {
                repeat(50) {
                    if (composeRule.onAllNodesWithText(marker, substring = true).fetchSemanticsNodes().isNotEmpty()) return
                    select(key)
                }
                throw AssertionError("Missing page $marker")
            }
            for (mono in listOf(false,true)) {
                if (prefs.getBoolean("mono",false) != mono) {
                    select(R.string.trace_text)
                    select(if (mono) R.string.trace_technical else R.string.trace_reading)
                }
                assertEquals(mono,prefs.getBoolean("mono",false))
                val sizes = listOf(R.string.trace_compact, R.string.trace_normal, R.string.trace_large)
                for ((index,size) in sizes.withIndex()) {
                    select(R.string.trace_text)
                    select(size)
                    assertEquals(index,prefs.getInt("size",-1))
                    until("LAST17", R.string.trace_next)
                    select(R.string.trace_help)
                    composeRule.onNodeWithText("HELP17").assertExists()
                    select(R.string.trace_back)
                    until("FIRST17", R.string.trace_previous)
                }
            }
        } finally {
            prefs.edit().putBoolean("mono",oldMono).putInt("size",oldSize).apply()
        }
    }

    @Test
    fun sectionsAreListedInOrder() {
        setSections()

        val tops = PlaybackSection.entries.map { section ->
            composeRule.onNodeWithTag(PlaybackSettingsTestTags.section(section))
                .fetchSemanticsNode()
                .boundsInRoot
                .top
        }
        assertEquals(tops.sorted(), tops)
    }

    @Test
    fun frameRateAndDolbyVisionLiveUnderVideo() {
        setSections()

        expand(PlaybackSection.AUDIO)
        expand(PlaybackSection.VIDEO)

        assertRowCount(R.string.playback_afr_mode, PlaybackSection.VIDEO, 1)
        assertRowCount(R.string.dv7_handling_title, PlaybackSection.VIDEO, 1)
        assertRowCount(R.string.playback_afr_mode, PlaybackSection.AUDIO, 0)
        assertRowCount(R.string.dv7_handling_title, PlaybackSection.AUDIO, 0)
        assertRowCount(R.string.audio_decoder_priority, PlaybackSection.AUDIO, 1)
    }

    @Test
    fun nextEpisodeRowsLiveUnderUpNextNotStreamSelection() {
        setSections(PlayerSettings(streamAutoPlayNextEpisodeEnabled = true))

        expand(PlaybackSection.STREAM_SELECTION)
        expand(PlaybackSection.UP_NEXT)

        assertRowCount(R.string.autoplay_next_episode, PlaybackSection.UP_NEXT, 1)
        assertRowCount(R.string.still_watching_setting_title, PlaybackSection.UP_NEXT, 1)
        assertRowCount(R.string.autoplay_next_episode, PlaybackSection.STREAM_SELECTION, 0)
        assertRowCount(R.string.autoplay_stream_selection, PlaybackSection.STREAM_SELECTION, 1)
    }

    @Test
    fun externalPlayerOptionsOnlyAppearForExternalPlayers() {
        setSections(PlayerSettings(playerPreference = PlayerPreference.INTERNAL))
        expand(PlaybackSection.PLAYER)
        assertRowCount(R.string.playback_external_forward_subtitles, PlaybackSection.PLAYER, 0)
    }

    @Test
    fun skipSegmentsGroupsAutomaticSkipping() {
        setSections()

        expand(PlaybackSection.SKIP_SEGMENTS)

        assertRowCount(R.string.playback_skip_intro, PlaybackSection.SKIP_SEGMENTS, 1)
        assertRowCount(R.string.auto_skip_recap, PlaybackSection.SKIP_SEGMENTS, 1)
        assertRowCount(R.string.auto_skip_movie_credits, PlaybackSection.SKIP_SEGMENTS, 1)
        assertRowCount(R.string.playback_skip_intro, PlaybackSection.PLAYER_INTERFACE, 0)
    }

    @Test
    fun onlySectionHeadersShowIcons() {
        val settings = PlayerSettings(
            playerPreference = PlayerPreference.ASK_EVERY_TIME,
            streamAutoPlayNextEpisodeEnabled = true
        )
        setSections(settings)

        visiblePlaybackSections(settings).forEach { section ->
            expand(section)
            composeRule.onAllNodes(
                hasTestTag(SettingsTestTags.ROW_ICON) and
                    hasAnyAncestor(hasTestTag(PlaybackSettingsTestTags.section(section))),
                useUnmergedTree = true
            ).assertCountEquals(1)
            collapse(section)
        }
    }

    @Test
    fun bufferSectionIsHiddenForLibmpvOnly() {
        setSections(PlayerSettings(internalPlayerEngine = InternalPlayerEngine.MVP_PLAYER))

        composeRule.onAllNodes(hasTestTag(PlaybackSettingsTestTags.section(PlaybackSection.BUFFER_NETWORK)))
            .assertCountEquals(0)
        assertTrue(
            composeRule.onAllNodes(hasTestTag(PlaybackSettingsTestTags.section(PlaybackSection.VIDEO)))
                .fetchSemanticsNodes().size == 1
        )
    }

    private fun setSections(settings: PlayerSettings = PlayerSettings()) {
        composeRule.setContent {
            NuvioTheme {
                Box(modifier = Modifier.requiredHeight(6000.dp)) {
                    PlaybackSettingsSections(
                        playerSettings = settings,
                        p2p = P2pSettingsUi(),
                        transparentLetterbox = false,
                        zeroDoviLevel5 = false,
                        releaseDecoderOnBackground = false,
                        onUpdate = {},
                        onOpenDialog = {},
                        onMemorySettingChanged = {},
                        onClearTorrentCache = {}
                    )
                }
            }
        }
    }

    private fun expand(section: PlaybackSection) = toggle(section, R.string.layout_closed)

    private fun collapse(section: PlaybackSection) = toggle(section, R.string.layout_open)

    private fun toggle(section: PlaybackSection, currentState: Int) {
        composeRule.onNode(
            hasClickAction() and
                hasText(context.getString(section.title)) and
                hasText(context.getString(currentState)) and
                hasAnyAncestor(hasTestTag(PlaybackSettingsTestTags.section(section)))
        ).performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
    }

    private fun assertRowCount(titleRes: Int, section: PlaybackSection, expected: Int) {
        composeRule.onAllNodes(
            hasText(context.getString(titleRes)) and
                hasAnyAncestor(hasTestTag(PlaybackSettingsTestTags.section(section)))
        ).assertCountEquals(expected)
    }
}
