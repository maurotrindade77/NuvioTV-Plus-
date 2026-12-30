package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import androidx.media3.extractor.text.CuesWithTiming
import com.nuvio.tv.data.local.LibassRenderMode
import com.nuvio.tv.domain.model.Subtitle
import com.nuvio.tv.ui.screens.player.PlayerRuntimeController.RememberedSubtitleSelection
import com.nuvio.tv.ui.screens.player.PlayerRuntimeController.RememberedTrackSelection
import com.nuvio.tv.ui.screens.player.PlayerRuntimeController.TrackPreference
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class C50SubtitlesTest {
    private val jp = RememberedTrackSelection("ja", "Original", "jp")
    private val signs = TrackInfo(0, "Signs", "en", "signs", isForced = true)
    private val choice = PlayerUiState(
        audioTracks = listOf(TrackInfo(0, "Original", "ja", "jp")),
        selectedAudioTrackIndex = 0,
        subtitleTracks = listOf(signs),
        selectedSubtitleTrackIndex = 0
    )

    @Test fun pendingAudioDoesNotEraseForcedCaption() {
        val result = rebuildTracks(choice, TrackPreference(audio = jp), null, null, false)!!
        assertEquals(jp, result.audio)
        val sub = (result.subtitle as RememberedSubtitleSelection.Internal).track
        assertEquals("signs", sub.trackId)
        assertEquals(true, sub.isForcedHint)
    }

    @Test fun disabledCaptionsSurviveAlongsideRestoredAudio() {
        val off = TrackPreference(subtitle = RememberedSubtitleSelection.Disabled)
        val result = rebuildTracks(choice, off, TrackPreference(audio = jp), null, true)!!
        assertEquals(RememberedSubtitleSelection.Disabled, result.subtitle)
        assertEquals(jp, result.audio)
    }

    @Test fun newerManualAudioWinsOverPreviousRestore() {
        val previous = TrackPreference(audio = RememberedTrackSelection("en", "Dub"))
        assertEquals(jp, rebuildTracks(choice, previous, TrackPreference(audio = jp), null, true)?.audio)
    }

    @Test fun recoveryUsesActiveTracksWithoutSavedSettings() {
        val state = choice.copy(selectedAddonSubtitle = Subtitle("s", "https://example.invalid/s.ass", "pt", "A", null))
        val result = rebuildTracks(state, null, null, null, true)!!
        assertEquals("jp", result.audio?.trackId)
        assertEquals("s", (result.subtitle as RememberedSubtitleSelection.Addon).id)
        assertNull(rebuildTracks(PlayerUiState(), null, null, null, true))
    }

    @Test fun requiresAnActiveRenderer() {
        val ass = MimeTypes.TEXT_SSA
        assertTrue(supportsExternalAss(ass, true, LibassRenderMode.OVERLAY, false))
        assertFalse(supportsExternalAss(ass, false, LibassRenderMode.OVERLAY, true))
        assertFalse(supportsExternalAss(ass, true, LibassRenderMode.VIDEO_EFFECT, false))
        assertTrue(supportsExternalAss(ass, true, LibassRenderMode.VIDEO_EFFECT, true))
        assertFalse(supportsExternalAss(MimeTypes.TEXT_VTT, true, LibassRenderMode.OVERLAY, true))
    }

    @Test fun errorBodiesCannotReplaceTheSelectedSubtitle() {
        assertFalse(hasAssDialogues("<html>rate limit</html>"))
        assertFalse(hasAssDialogues("[Events]\nFormat: Layer,Start,End"))
        assertFalse(hasAssDialogues("Dialogue: bad"))
        assertTrue(hasAssDialogues("[Script Info]\r\n[Events]\r\n Dialogue: 0,0:00:01.00,0:00:03.00"))
    }

    @Test fun rendererGetsOnlyTheExternalTextTrack() {
        val group = externalAssTracks.groups.single()
        assertTrue(group.isTrackSelected(0))
        assertEquals(C.TRACK_TYPE_TEXT, group.type)
        assertEquals(MimeTypes.TEXT_SSA, group.getTrackFormat(0).sampleMimeType)
        assertTrue(PlayerSubtitleUtils.isAssOrSsaSelected(externalAssTracks, null))
    }

    private fun cue(i: Int, start: Long, duration: Long) = CuesWithTiming(
        listOf(Cue.Builder().setText(i.toString()).build()), start, duration
    )

    @Test fun randomSeeksOverlapTiesAndEndBoundariesMatchLinearReference() {
        val cues = List(600) { i -> cue(i, (i / 2) * 800_000L, if (i % 27 == 0) 7_000_000L else 2_000_000L) }
        val index = ActiveCueIndex(cues)
        val random = Random(50)
        fun checkAt(t: Long) = assertEquals(collectActiveSidecarCues(cues, t), index.at(t))
        cues.forEach { checkAt(it.startTimeUs); checkAt(it.endTimeUs - 1); checkAt(it.endTimeUs) }
        repeat(3000) { checkAt(random.nextLong(250_000_000L)) }
    }

    @Test fun emptyAndOpenEndedTracks() {
        assertTrue(ActiveCueIndex(emptyList()).at(0).isEmpty())
        val cues = listOf(cue(1, 0, C.TIME_UNSET), cue(2, 10, 20))
        val index = ActiveCueIndex(cues)
        listOf(-1L, 0L, 10L, 29L, 30L, 99L).forEach {
            assertEquals(collectActiveSidecarCues(cues, it), index.at(it))
        }
    }
}
